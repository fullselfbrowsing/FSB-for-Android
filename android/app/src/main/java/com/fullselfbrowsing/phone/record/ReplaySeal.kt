package com.fullselfbrowsing.phone.record

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

internal class ReplaySeal(
    private val signingKey: () -> KeyPair?,
    private val verificationKey: () -> PublicKey?,
) {
    fun sign(manifest: JSONObject): SealedManifest? = runCatching {
        val key = signingKey() ?: return null
        val payload = canonical(manifest)
        val bytes = payload.toByteArray(Charsets.UTF_8)
        val signature = Signature.getInstance(ALGORITHM).apply {
            initSign(key.private)
            update(bytes)
        }.sign()
        SealedManifest(payload, encode(signature), encode(key.public.encoded), digest(key.public.encoded), digest(bytes))
    }.getOrNull()

    fun verify(
        manifest: JSONObject,
        payload: String,
        signature: String,
        hash: String,
        publicKey: String,
        signerKid: String,
    ): Boolean = runCatching {
        if (payload.isEmpty() || signature.isEmpty() || payload != canonical(manifest)) return false
        val bytes = payload.toByteArray(Charsets.UTF_8)
        if (hash != digest(bytes)) return false
        val key = verificationKey() ?: return false
        if (publicKey != encode(key.encoded) || signerKid != digest(key.encoded)) return false
        Signature.getInstance(ALGORITHM).run {
            initVerify(key)
            update(bytes)
            verify(Base64.getDecoder().decode(signature))
        }
    }.getOrDefault(false)

    companion object {
        private const val ALIAS = "fsb-phone-replay-v1"
        private const val ALGORITHM = "SHA256withECDSA"

        fun android(): ReplaySeal = ReplaySeal(
            signingKey = { loadOrCreate() },
            verificationKey = { store().getCertificate(ALIAS)?.publicKey },
        )

        @Synchronized
        private fun loadOrCreate(): KeyPair {
            val store = store()
            val private = store.getKey(ALIAS, null) as? PrivateKey
            if (private != null) return KeyPair(store.getCertificate(ALIAS).publicKey, private)
            return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build(),
                )
            }.generateKeyPair()
        }

        private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
        private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        private fun canonical(value: Any?): String = when (value) {
            is JSONObject -> value.keys().asSequence().sorted().joinToString(",", "{", "}") {
                "${JSONObject.quote(it)}:${canonical(value.opt(it))}"
            }
            is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.opt(it)) }
            null, JSONObject.NULL -> "null"
            is Number, is Boolean -> value.toString()
            else -> JSONObject.quote(value.toString())
        }
    }
}

internal data class SealedManifest(
    val payload: String,
    val signature: String,
    val publicKey: String,
    val signerKid: String,
    val hash: String,
)
