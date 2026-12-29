package io.github.rinceyuan.pilot.wear

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Installs the band app bundled in the APK (assets/band/pilot-band.rpk, see bundleBandRpk in build.gradle.kts) by
 * handing it to 表盘自定义工具, whose file handler opens its Band 8 Pro Bluetooth installer with the file selected.
 */
object BandAppInstaller {
    const val TOOL_PACKAGE = "tech.pingx.watchface"
    private const val TOOL_ACTIVITY = "com.givemefive.ble.FileOpenActivity"
    private const val ASSET = "band/pilot-band.rpk"

    data class BundledApp(val versionName: String, val versionCode: Int)

    /** The bundled band app's version, or null when this APK was built without one. */
    fun bundled(context: Context): BundledApp? = runCatching {
        context.assets.open(ASSET).use { readManifest(it) }
    }.getOrNull()

    fun isToolInstalled(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(TOOL_PACKAGE, 0) }.isSuccess

    /** Opens the installer; the error message to show otherwise. */
    fun install(context: Context): Result<Unit> = runCatching {
        val app = bundled(context) ?: error("这个 Pilot 安装包没有内置手环应用")
        check(isToolInstalled(context)) { "未安装表盘自定义工具" }
        // The tool only accepts content URIs whose path ends in .rpk.
        val dir = File(context.cacheDir, "band").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "io.github.rinceyuan.pilot.${app.versionName}.rpk")
        context.assets.open(ASSET).use { input -> file.outputStream().use { input.copyTo(it) } }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setComponent(ComponentName(TOOL_PACKAGE, TOOL_ACTIVITY))
            .setDataAndType(uri, "application/octet-stream")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            error("表盘自定义工具版本不支持直接打开安装包")
        }
    }

    /** Reads versionName/versionCode from the RPK's manifest.json. */
    internal fun readManifest(rpk: InputStream): BundledApp? {
        ZipInputStream(rpk).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: return null
                if (entry.name != "manifest.json") continue
                val obj = Json.parseToJsonElement(zip.readBytes().decodeToString()) as? JsonObject ?: return null
                val name = obj["versionName"]?.jsonPrimitive?.contentOrNull ?: return null
                val code = obj["versionCode"]?.jsonPrimitive?.intOrNull ?: return null
                return BundledApp(name, code)
            }
        }
    }

    /** True when [reported] (what the band app says it runs) is older than [bundled]. */
    fun isOutdated(reported: String, bundled: String): Boolean {
        val a = reported.split('.').map { it.toIntOrNull() ?: 0 }
        val b = bundled.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x < y
        }
        return false
    }
}
