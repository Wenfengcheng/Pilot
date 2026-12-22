package io.github.rinceyuan.pilot.crypto

import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.hybrid.HpkeParameters
import com.google.crypto.tink.hybrid.HpkePublicKey
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.util.Bytes
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.security.SecureRandom
import java.util.Base64

object HpkeSealer {
    @Volatile
    private var registered = false

    private val random = SecureRandom()

    private fun ensureRegistered() {
        if (!registered) {
            synchronized(this) {
                if (!registered) {
                    HybridConfig.register()
                    registered = true
                }
            }
        }
    }

    /**
     * Seals an OAuth token with RFC 9180 HPKE Base Mode
     * (DHKEM_X25519_HKDF_SHA256 / HKDF_SHA256 / AES_256_GCM / NO_PREFIX)
     * in the exact `copilot-sealed.v1.<keyId>.<b64url>` format expected by AHP v1.1.0.
     */
    fun sealAuthToken(
        keyId: String,
        publicKeyBase64Url: String,
        challenge: String,
        oauthToken: String,
        resource: String = "https://api.github.com",
        issuedAtEpochSec: Long = System.currentTimeMillis() / 1000L
    ): String {
        val nonceBytes = ByteArray(16).also { random.nextBytes(it) }
        val nonceHex = nonceBytes.joinToString("") { "%02x".format(it) }

        val payloadJson = buildJsonObject {
            put("cty", "text")
            putJsonObject("ctx") {
                put("purpose", "auth-token")
                put("resource", resource)
                putJsonObject("connection") {
                    put("challenge", challenge)
                    put("nonce", nonceHex)
                    put("issuedAt", issuedAtEpochSec)
                }
            }
            put("value", oauthToken)
        }.toString()

        val rawPublicKey = decodeBase64Url(publicKeyBase64Url)
        val sealedBytes = sealRaw(rawPublicKey, payloadJson.toByteArray(Charsets.UTF_8))
        return "copilot-sealed.v1.$keyId.${encodeBase64UrlNoPad(sealedBytes)}"
    }

    fun sealRaw(recipientPublicKeyBytes: ByteArray, plaintext: ByteArray): ByteArray {
        ensureRegistered()
        val params = HpkeParameters.builder()
            .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
            .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
            .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
            .setVariant(HpkeParameters.Variant.NO_PREFIX)
            .build()

        val pubKey = HpkePublicKey.create(params, Bytes.copyFrom(recipientPublicKeyBytes), null)
        val handle = KeysetHandle.newBuilder()
            .addEntry(KeysetHandle.importKey(pubKey).withFixedId(1).makePrimary())
            .build()

        val encryptor = handle.getPrimitive(RegistryConfiguration.get(), HybridEncrypt::class.java)
        return encryptor.encrypt(plaintext, ByteArray(0))
    }

    fun decodeBase64Url(input: String): ByteArray {
        val normalized = input.trim().replace('-', '+').replace('_', '/')
        val pad = (4 - (normalized.length % 4)) % 4
        return Base64.getDecoder().decode(normalized + "=".repeat(pad))
    }

    fun encodeBase64UrlNoPad(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
