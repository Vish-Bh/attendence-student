package com.collegespace.studentattendance

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.StrongBoxUnavailableException
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

data class DeviceKeyMaterial(
    val publicKey: String,
    val attestationChain: List<String>,
    val strongBoxBacked: Boolean,
)

object DeviceEnrollment {
    private const val KEY_ALIAS = "collegespace-attendance-device-key"

    fun createAttestedKeyPair(context: Context, challenge: ByteArray): DeviceKeyMaterial {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val strongBoxAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        val strongBoxBacked = if (strongBoxAvailable) {
            try {
                generateKeyPair(keyStore, challenge, useStrongBox = true)
                true
            } catch (_: StrongBoxUnavailableException) {
                if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
                generateKeyPair(keyStore, challenge, useStrongBox = false)
                false
            }
        } else {
            generateKeyPair(keyStore, challenge, useStrongBox = false)
            false
        }

        val privateKey = keyStore.getKey(KEY_ALIAS, null) as PrivateKey
        val keyInfo = KeyFactory.getInstance(privateKey.algorithm, "AndroidKeyStore")
            .getKeySpec(privateKey, KeyInfo::class.java)
        if (!keyInfo.isInsideSecureHardware) {
            keyStore.deleteEntry(KEY_ALIAS)
            throw SecurityException("This device cannot protect its attendance key in secure hardware.")
        }

        val chain = keyStore.getCertificateChain(KEY_ALIAS)
            ?: throw SecurityException("Android did not provide the hardware key attestation chain.")
        if (chain.isEmpty()) throw SecurityException("Android returned an empty attestation chain.")
        return DeviceKeyMaterial(
            publicKey = Base64.getEncoder().encodeToString(keyStore.getCertificate(KEY_ALIAS).publicKey.encoded),
            attestationChain = chain.map { Base64.getEncoder().encodeToString(it.encoded) },
            strongBoxBacked = strongBoxBacked,
        )
    }

    private fun generateKeyPair(keyStore: KeyStore, challenge: ByteArray, useStrongBox: Boolean) {
        if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setAttestationChallenge(challenge)
            .setUserAuthenticationRequired(false)
        if (useStrongBox) builder.setIsStrongBoxBacked(true)
        generator.initialize(builder.build())
        generator.generateKeyPair()
    }

    fun clearKeyPair() {
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            if (containsAlias(KEY_ALIAS)) deleteEntry(KEY_ALIAS)
        }
    }

    fun signPayload(payload: String): String {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val privateKey = keyStore.getKey(KEY_ALIAS, null) as PrivateKey
        val signature = Signature.getInstance("SHA256withECDSA").apply {
            initSign(privateKey)
            update(payload.toByteArray(Charsets.UTF_8))
        }
        return Base64.getEncoder().encodeToString(signature.sign())
    }

    fun publicKeyPem(publicKeyBase64: String): String {
        val decoded = Base64.getDecoder().decode(publicKeyBase64)
        val encoded = Base64.getEncoder().encodeToString(
            KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(decoded))
                .encoded,
        )
        return "-----BEGIN PUBLIC KEY-----\n${encoded.chunked(64).joinToString("\n")}\n-----END PUBLIC KEY-----"
    }

    fun deviceModel(): String =
        "${Build.MANUFACTURER} ${Build.MODEL}".trim()
}
