package dev.zophop.plugin.p2p

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.generators.MLDSAKeyPairGenerator
import org.bouncycastle.crypto.generators.MLKEMKeyPairGenerator
import org.bouncycastle.crypto.generators.X25519KeyPairGenerator
import org.bouncycastle.crypto.kems.MLKEMExtractor
import org.bouncycastle.crypto.kems.MLKEMGenerator
import org.bouncycastle.crypto.params.MLDSAKeyGenerationParameters
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters
import org.bouncycastle.crypto.params.MLKEMKeyGenerationParameters
import org.bouncycastle.crypto.params.MLKEMParameters
import org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters
import org.bouncycastle.crypto.params.MLKEMPublicKeyParameters
import org.bouncycastle.crypto.params.X25519KeyGenerationParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.crypto.signers.MLDSASigner
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Post-Quantum Hybrid cryptography and PIN pairing rate-limiter for ZopHop P2P (`enc:p2p:v2:`).
 *
 * - Key exchange: **X25519 + ML-KEM-768 (FIPS 203)** via BouncyCastle 1.87.
 * - Identity signatures: **ML-DSA-65 (FIPS 204)**.
 * - QR pairing commitment: compact SHA-256 fingerprint of the hybrid public key bundle
 *   so QR codes remain scannable even though ML-KEM/ML-DSA keys are >1 KB.
 * - Symmetric ratchet: HKDF-derived per-step session keys for forward secrecy.
 */
object P2pHybridPqc {
    const val E2EE_PREFIX_V2 = "enc:p2p:v2:"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val HMAC_SHA256 = "HmacSHA256"
    private val secureRandom = SecureRandom()

    data class HybridIdentityKeys(
        val x25519Public: ByteArray,
        val x25519Private: ByteArray,
        val mlKem768Public: ByteArray,
        val mlKem768Private: ByteArray,
        val mlDsa65Public: ByteArray,
        val mlDsa65Private: ByteArray,
    )

    data class HybridSessionEncapsulation(
        val sessionKey: ByteArray,
        val x25519EphemeralPublic: ByteArray,
        val mlKemCiphertext: ByteArray,
    )

    fun generateIdentityKeys(): HybridIdentityKeys {
        val xPair = X25519KeyPairGenerator().apply { init(X25519KeyGenerationParameters(secureRandom)) }.generateKeyPair()
        val kemPair =
            MLKEMKeyPairGenerator()
                .apply { init(MLKEMKeyGenerationParameters(secureRandom, MLKEMParameters.ml_kem_768)) }
                .generateKeyPair()
        val dsaPair =
            MLDSAKeyPairGenerator()
                .apply { init(MLDSAKeyGenerationParameters(secureRandom, MLDSAParameters.ml_dsa_65)) }
                .generateKeyPair()

        return HybridIdentityKeys(
            x25519Public = (xPair.public as X25519PublicKeyParameters).encoded,
            x25519Private = (xPair.private as X25519PrivateKeyParameters).encoded,
            mlKem768Public = (kemPair.public as MLKEMPublicKeyParameters).encoded,
            mlKem768Private = (kemPair.private as MLKEMPrivateKeyParameters).encoded,
            mlDsa65Public = (dsaPair.public as MLDSAPublicKeyParameters).encoded,
            mlDsa65Private = (dsaPair.private as MLDSAPrivateKeyParameters).encoded,
        )
    }

    /**
     * Compact SHA-256 hex commitment safe to embed inside a QR pairing payload.
     */
    fun computeHybridKeyCommitment(
        x25519Public: ByteArray,
        mlKem768Public: ByteArray,
        mlDsa65Public: ByteArray,
    ): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(x25519Public)
        md.update(mlKem768Public)
        md.update(mlDsa65Public)
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun encapsulateSession(
        peerX25519Public: ByteArray,
        peerMlKem768Public: ByteArray,
    ): HybridSessionEncapsulation {
        val ephPair = X25519KeyPairGenerator().apply { init(X25519KeyGenerationParameters(secureRandom)) }.generateKeyPair()
        val xAgreement = X25519Agreement().apply { init(ephPair.private as X25519PrivateKeyParameters) }
        val xSecret = ByteArray(xAgreement.agreementSize)
        xAgreement.calculateAgreement(X25519PublicKeyParameters(peerX25519Public, 0), xSecret, 0)

        val encap = MLKEMGenerator(secureRandom).generateEncapsulated(MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_768, peerMlKem768Public))
        val combined = xSecret + encap.secret
        return try {
            HybridSessionEncapsulation(
                sessionKey = hkdfSha256(combined, "zophop-p2p-hybrid-v2"),
                x25519EphemeralPublic = (ephPair.public as X25519PublicKeyParameters).encoded,
                mlKemCiphertext = encap.encapsulation,
            )
        } finally {
            xSecret.fill(0)
            encap.secret.fill(0)
            combined.fill(0)
        }
    }

    fun decapsulateSession(
        myX25519Private: ByteArray,
        myMlKem768Private: ByteArray,
        x25519EphemeralPublic: ByteArray,
        mlKemCiphertext: ByteArray,
    ): ByteArray {
        val xAgreement = X25519Agreement().apply { init(X25519PrivateKeyParameters(myX25519Private, 0)) }
        val xSecret = ByteArray(xAgreement.agreementSize)
        xAgreement.calculateAgreement(X25519PublicKeyParameters(x25519EphemeralPublic, 0), xSecret, 0)
        val kemSecret = MLKEMExtractor(MLKEMPrivateKeyParameters(MLKEMParameters.ml_kem_768, myMlKem768Private)).extractSecret(mlKemCiphertext)
        val combined = xSecret + kemSecret
        return try {
            hkdfSha256(combined, "zophop-p2p-hybrid-v2")
        } finally {
            xSecret.fill(0)
            kemSecret.fill(0)
            combined.fill(0)
        }
    }

    fun signMlDsa65(
        message: ByteArray,
        mlDsa65Private: ByteArray,
    ): ByteArray {
        val signer = MLDSASigner()
        signer.init(true, MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_65, mlDsa65Private))
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    fun verifyMlDsa65(
        message: ByteArray,
        signature: ByteArray,
        mlDsa65Public: ByteArray,
    ): Boolean {
        val verifier = MLDSASigner()
        verifier.init(false, MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_65, mlDsa65Public))
        verifier.update(message, 0, message.size)
        return verifier.verifySignature(signature)
    }

    /**
     * Advances a symmetric chain key for per-message forward secrecy.
     * Caller should zero/discard the previous [chainKey] after deriving the message key.
     */
    fun ratchetChainKey(chainKey: ByteArray): Pair<ByteArray, ByteArray> {
        val nextChain = hmacSha256(chainKey, byteArrayOf(0x02))
        val messageKey = hmacSha256(chainKey, byteArrayOf(0x01))
        return nextChain to messageKey
    }

    fun encryptV2(
        plaintext: String,
        messageKey: ByteArray,
        aad: String = "",
    ): String {
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(messageKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad.toByteArray(StandardCharsets.UTF_8))
        val ct = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return E2EE_PREFIX_V2 + Base64.getEncoder().encodeToString(iv + ct)
    }

    fun decryptV2(
        encrypted: String,
        messageKey: ByteArray,
        aad: String = "",
    ): String? {
        if (!encrypted.startsWith(E2EE_PREFIX_V2)) return null
        val raw = runCatching { Base64.getDecoder().decode(encrypted.removePrefix(E2EE_PREFIX_V2)) }.getOrNull()
            ?: return null
        if (raw.size <= GCM_IV_BYTES) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(messageKey, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, raw, 0, GCM_IV_BYTES),
            )
            if (aad.isNotEmpty()) cipher.updateAAD(aad.toByteArray(StandardCharsets.UTF_8))
            String(cipher.doFinal(raw, GCM_IV_BYTES, raw.size - GCM_IV_BYTES), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun hkdfSha256(
        ikm: ByteArray,
        info: String,
    ): ByteArray {
        val prk = hmacSha256(ByteArray(32), ikm)
        return try {
            hmacSha256(prk, info.toByteArray(StandardCharsets.UTF_8) + byteArrayOf(0x01))
        } finally {
            prk.fill(0)
        }
    }

    private fun hmacSha256(
        key: ByteArray,
        data: ByteArray,
    ): ByteArray {
        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(SecretKeySpec(key, HMAC_SHA256))
        return mac.doFinal(data)
    }
}

/**
 * Exponential-backoff online rate limiter defending 6-digit PIN pairing against brute force.
 */
class PinPairingRateLimiter(
    private val maxFreeAttempts: Int = 5,
    private val baseLockoutMs: Long = 30_000L,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val failedAttempts = ConcurrentHashMap<String, Int>()
    private val lockedUntilMs = ConcurrentHashMap<String, Long>()

    fun isAllowed(peerKey: String): Boolean {
        val until = lockedUntilMs[peerKey] ?: return true
        if (clockMs() >= until) {
            lockedUntilMs.remove(peerKey)
            return true
        }
        return false
    }

    fun recordFailure(peerKey: String) {
        val count = (failedAttempts[peerKey] ?: 0) + 1
        failedAttempts[peerKey] = count
        if (count >= maxFreeAttempts) {
            val shift = (count - maxFreeAttempts).coerceIn(0, 6)
            lockedUntilMs[peerKey] = clockMs() + (baseLockoutMs shl shift)
        }
    }

    fun recordSuccess(peerKey: String) {
        failedAttempts.remove(peerKey)
        lockedUntilMs.remove(peerKey)
    }
}
