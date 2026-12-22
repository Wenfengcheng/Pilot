package io.github.rinceyuan.pilot.auth

import io.github.rinceyuan.pilot.data.AccessTokenResponse
import io.github.rinceyuan.pilot.data.DeviceCodeResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class GitHubDeviceAuth(
    private val http: OkHttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    companion object {
        // GitHub CLI public OAuth App Client ID and exact default scope (`repo read:org gist`).
        const val CLIENT_ID = "178c6fc778ccc68e1d6a"
        const val SCOPE = "repo read:org gist"
        private const val USER_AGENT = "Pilot-Android/1.0"
        private const val MAX_CONSECUTIVE_IO_ERRORS = 5
    }

    suspend fun requestDeviceCode(): DeviceCodeResponse = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("client_id", CLIENT_ID)
            .add("scope", SCOPE)
            .build()

        val req = Request.Builder()
            .url("https://github.com/login/device/code")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()

        http.newCall(req).execute().use { resp ->
            val raw = resp.body.string()
            if (!resp.isSuccessful) {
                throw IllegalStateException("获取设备码失败 (HTTP ${resp.code}): ${raw.take(200)}")
            }
            json.decodeFromString<DeviceCodeResponse>(raw)
        }
    }

    suspend fun pollForAccessToken(deviceCode: DeviceCodeResponse): String {
        var intervalSec = deviceCode.interval.coerceAtLeast(5)
        val deadlineMs = System.currentTimeMillis() + deviceCode.expiresIn * 1000L
        var consecutiveIoErrors = 0

        while (System.currentTimeMillis() < deadlineMs) {
            delay(intervalSec * 1000L)
            val result = try {
                withContext(Dispatchers.IO) {
                    val body = FormBody.Builder()
                        .add("client_id", CLIENT_ID)
                        .add("device_code", deviceCode.deviceCode)
                        .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                        .build()

                    val req = Request.Builder()
                        .url("https://github.com/login/oauth/access_token")
                        .header("Accept", "application/json")
                        .header("User-Agent", USER_AGENT)
                        .post(body)
                        .build()

                    http.newCall(req).execute().use { resp ->
                        val raw = resp.body.string()
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("轮询登录状态失败 (HTTP ${resp.code}): ${raw.take(200)}")
                        }
                        json.decodeFromString<AccessTokenResponse>(raw)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // App is often backgrounded while the user finishes browser/MFA login; tolerate brief network blips
                consecutiveIoErrors += 1
                if (consecutiveIoErrors >= MAX_CONSECUTIVE_IO_ERRORS) {
                    throw IllegalStateException("轮询登录网络持续失败: ${e.message ?: "连接中断"}", e)
                }
                continue
            }
            consecutiveIoErrors = 0

            if (!result.accessToken.isNullOrBlank()) {
                return result.accessToken
            }

            when (result.error) {
                "authorization_pending" -> continue
                "slow_down" -> {
                    intervalSec = (result.interval ?: (intervalSec + 5)).coerceAtLeast(intervalSec + 5)
                }
                "expired_token" -> throw IllegalStateException("设备码已过期，请重新获取")
                "access_denied" -> throw IllegalStateException("已取消授权")
                else -> throw IllegalStateException(result.errorDescription ?: result.error ?: "登录失败")
            }
        }
        throw IllegalStateException("等待授权超时，请重试")
    }
}
