package dev.zophop.feature.backup

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.generators.MLKEMKeyPairGenerator
import org.bouncycastle.crypto.generators.X25519KeyPairGenerator
import org.bouncycastle.crypto.kems.MLKEMExtractor
import org.bouncycastle.crypto.kems.MLKEMGenerator
import org.bouncycastle.crypto.params.MLKEMKeyGenerationParameters
import org.bouncycastle.crypto.params.MLKEMParameters
import org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters
import org.bouncycastle.crypto.params.MLKEMPublicKeyParameters
import org.bouncycastle.crypto.params.X25519KeyGenerationParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import java.security.SecureRandom

/**
 * Hybrid Post-Quantum Key Encapsulation Mechanism (KEM) for ZopHop cloud and portable backups.
 *
 * Combines classical **X25519** with NIST **FIPS 203 ML-KEM-1024** via BouncyCastle 1.87:
 * `KEK = HKDF-SHA256(x25519SharedSecret || mlKemSharedSecret, info = "zophop-pq-backup-v1")`
 *
 * An attacker must break BOTH X25519 AND ML-KEM-1024 to recover the wrapped Backup Root Key.
 */
object PostQuantumHybridCrypto {
    const val HYBRID_INFO = "zophop-pq-backup-v1"
    private val secureRandom = SecureRandom()

    data class HybridKeyPair(
        val x25519PublicEncoded: ByteArray,
        val x25519PrivateEncoded: ByteArray,
        val mlKemPublicEncoded: ByteArray,
        val mlKemPrivateEncoded: ByteArray,
    )

    data class HybridEncapsulation(
        val sharedKey: ByteArray,
        val x25519EphemeralPublic: ByteArray,
        val mlKemCiphertext: ByteArray,
    )

    fun generateBackupHybridKeyPair(): HybridKeyPair {
        val xGen = X25519KeyPairGenerator().apply { init(X25519KeyGenerationParameters(secureRandom)) }
        val xPair = xGen.generateKeyPair()
        val xPub = xPair.public as X25519PublicKeyParameters
        val xPriv = xPair.private as X25519PrivateKeyParameters

        val kemGen =
            MLKEMKeyPairGenerator().apply {
                init(MLKEMKeyGenerationParameters(secureRandom, MLKEMParameters.ml_kem_1024))
            }
        val kemPair = kemGen.generateKeyPair()
        val kemPub = kemPair.public as MLKEMPublicKeyParameters
        val kemPriv = kemPair.private as MLKEMPrivateKeyParameters

        return HybridKeyPair(
            x25519PublicEncoded = xPub.encoded,
            x25519PrivateEncoded = xPriv.encoded,
            mlKemPublicEncoded = kemPub.encoded,
            mlKemPrivateEncoded = kemPriv.encoded,
        )
    }

    fun encapsulate(
        recipientX25519Public: ByteArray,
        recipientMlKemPublic: ByteArray,
        info: String = HYBRID_INFO,
    ): HybridEncapsulation {
        // 1. Classical X25519 ephemeral ECDH
        val ephGen = X25519KeyPairGenerator().apply { init(X25519KeyGenerationParameters(secureRandom)) }
        val ephPair = ephGen.generateKeyPair()
        val ephPriv = ephPair.private as X25519PrivateKeyParameters
        val ephPub = ephPair.public as X25519PublicKeyParameters
        val xAgreement = X25519Agreement().apply { init(ephPriv) }
        val xSecret = ByteArray(xAgreement.agreementSize)
        xAgreement.calculateAgreement(X25519PublicKeyParameters(recipientX25519Public, 0), xSecret, 0)

        // 2. Post-Quantum ML-KEM-1024 encapsulation
        val recipientKemPub = MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_1024, recipientMlKemPublic)
        val kemGenerator = MLKEMGenerator(secureRandom)
        val encap = kemGenerator.generateEncapsulated(recipientKemPub)
        val kemSecret = encap.secret
        val kemCiphertext = encap.encapsulation

        val combined = xSecret + kemSecret
        return try {
            HybridEncapsulation(
                sharedKey = BackupEnvelopeCrypto.deriveSubkey(combined, info),
                x25519EphemeralPublic = ephPub.encoded,
                mlKemCiphertext = kemCiphertext,
            )
        } finally {
            xSecret.fill(0)
            kemSecret.fill(0)
            combined.fill(0)
        }
    }

    fun decapsulate(
        recipientX25519Private: ByteArray,
        recipientMlKemPrivate: ByteArray,
        x25519EphemeralPublic: ByteArray,
        mlKemCiphertext: ByteArray,
        info: String = HYBRID_INFO,
    ): ByteArray {
        val xPriv = X25519PrivateKeyParameters(recipientX25519Private, 0)
        val xAgreement = X25519Agreement().apply { init(xPriv) }
        val xSecret = ByteArray(xAgreement.agreementSize)
        xAgreement.calculateAgreement(X25519PublicKeyParameters(x25519EphemeralPublic, 0), xSecret, 0)

        val kemPriv = MLKEMPrivateKeyParameters(MLKEMParameters.ml_kem_1024, recipientMlKemPrivate)
        val kemSecret = MLKEMExtractor(kemPriv).extractSecret(mlKemCiphertext)

        val combined = xSecret + kemSecret
        return try {
            BackupEnvelopeCrypto.deriveSubkey(combined, info)
        } finally {
            xSecret.fill(0)
            kemSecret.fill(0)
            combined.fill(0)
        }
    }
}
