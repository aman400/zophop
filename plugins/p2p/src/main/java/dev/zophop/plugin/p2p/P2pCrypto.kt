package dev.zophop.plugin.p2p

import android.annotation.SuppressLint
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import kotlin.math.abs

data class GeneratedCertIdentity(
    val certPem: String,
    val privateKeyBase64: String,
    val pinSha256: String,
)

object P2pCrypto {
    private const val CERT_VALIDITY_MS = 10L * 365L * 24L * 60L * 60L * 1000L
    private const val CLOCK_SKEW_TOLERANCE_MS = 300_000L
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val E2EE_PREFIX = "enc:p2p:v1:"
    private const val PEM_BEGIN = "-----BEGIN CERTIFICATE-----"
    private const val PEM_END = "-----END CERTIFICATE-----"
    private val secureRandom = SecureRandom()

    fun generatePeerId(): String =
        UUID.randomUUID().toString().replace("-", "").take(16)

    fun generateSharedSecret(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun generateNonce(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun generateShortPairingCode(): String =
        (100_000 + secureRandom.nextInt(900_000)).toString()

    fun generateSelfSignedIdentity(peerId: String): GeneratedCertIdentity {
        val keyPairGen = KeyPairGenerator.getInstance("EC")
        keyPairGen.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val keyPair = keyPairGen.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 60_000L)
        val notAfter = Date(now + CERT_VALIDITY_MS)
        val subject = X500Name("CN=zophop-peer-$peerId, O=ZopHop P2P")
        val serial = BigInteger(128, secureRandom).abs().max(BigInteger.ONE)

        val builder =
            JcaX509v3CertificateBuilder(
                subject,
                serial,
                notBefore,
                notAfter,
                subject,
                keyPair.public,
            )

        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
        builder.addExtension(
            Extension.keyUsage,
            true,
            KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyAgreement),
        )
        val extKeyUsage =
            DERSequence(
                ASN1EncodableVector().apply {
                    add(KeyPurposeId.id_kp_serverAuth)
                    add(KeyPurposeId.id_kp_clientAuth)
                },
            )
        builder.addExtension(Extension.extendedKeyUsage, false, extKeyUsage)

        val san = GeneralNames(GeneralName(GeneralName.uniformResourceIdentifier, "urn:zophop:peer:$peerId"))
        builder.addExtension(Extension.subjectAlternativeName, false, san)

        val signer = JcaContentSignerBuilder("SHA256withECDSA").build(keyPair.private)
        val holder = builder.build(signer)
        val certificate = JcaX509CertificateConverter().getCertificate(holder)

        val certPem = encodeCertificatePem(certificate)
        val privateKeyBase64 = Base64.getEncoder().encodeToString(keyPair.private.encoded)
        val pinSha256 = computeSpkiPin(certificate)

        return GeneratedCertIdentity(
            certPem = certPem,
            privateKeyBase64 = privateKeyBase64,
            pinSha256 = pinSha256,
        )
    }

    fun computeSpkiPin(certificate: X509Certificate): String {
        val spkiBytes = certificate.publicKey.encoded
        val digest = MessageDigest.getInstance("SHA-256").digest(spkiBytes)
        return "sha256/" + Base64.getEncoder().encodeToString(digest)
    }

    fun encodeCertificatePem(certificate: X509Certificate): String {
        val b64 = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(certificate.encoded)
        return "$PEM_BEGIN\n$b64\n$PEM_END"
    }

    fun parseCertificatePem(certPem: String): X509Certificate {
        val factory = CertificateFactory.getInstance("X.509")
        val normalized = certPem.trim()
        val bytes =
            if (normalized.contains(PEM_BEGIN)) {
                normalized.toByteArray(StandardCharsets.UTF_8)
            } else {
                Base64.getDecoder().decode(normalized)
            }
        return factory.generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
    }

    fun parseEcPrivateKey(privateKeyEncoded: String): PrivateKey {
        val cleaned =
            privateKeyEncoded
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("\\s+".toRegex(), "")
        val decoded = Base64.getDecoder().decode(cleaned)
        return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(decoded))
    }

    fun createServerSslContext(identity: P2pIdentity): SSLContext {
        val cert = parseCertificatePem(identity.certPem)
        val privateKey = parseEcPrivateKey(identity.privateKey)
        val alias = "p2p-server-key"

        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        keyStore.setKeyEntry(alias, privateKey, CharArray(0), arrayOf(cert))

        val singleKeyManager: KeyManager =
            object : X509ExtendedKeyManager() {
                override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> = arrayOf(alias)

                override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String = alias

                override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> = arrayOf(alias)

                override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String = alias

                override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?): String = alias

                override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?): String = alias

                override fun getCertificateChain(requestedAlias: String?): Array<X509Certificate> = arrayOf(cert)

                override fun getPrivateKey(requestedAlias: String?): PrivateKey = privateKey
            }

        return SSLContext.getInstance("TLS").apply {
            init(arrayOf(singleKeyManager), null, secureRandom)
        }
    }

    @SuppressLint("CustomX509TrustManager")
    fun createPinnedTrustManager(allowedPins: Set<String>): X509TrustManager {
        val normalizedAllowed = allowedPins.map { normalizePin(it) }.filter { it.isNotBlank() }.toSet()
        require(normalizedAllowed.isNotEmpty()) { "At least one SPKI SHA-256 pin is required" }

        return object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                verifyLeafPin(chain)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                verifyLeafPin(chain)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

            private fun verifyLeafPin(chain: Array<out X509Certificate>?) {
                val leaf = chain?.firstOrNull()
                    ?: throw CertificateException("Peer presented empty certificate chain")
                val actualPin = normalizePin(computeSpkiPin(leaf))
                val matches = normalizedAllowed.any { expected -> constantTimeEquals(actualPin, expected) }
                if (!matches) {
                    throw CertificateException("TLS certificate SPKI pin mismatch (expected=$normalizedAllowed, actual=$actualPin)")
                }
            }
        }
    }

    fun createPinnedSslContext(allowedPins: Set<String>): Pair<SSLContext, X509TrustManager> {
        val trustManager = createPinnedTrustManager(allowedPins)
        val sslContext =
            SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(trustManager), secureRandom)
            }
        return sslContext to trustManager
    }

    /**
     * P2P peers identify each other by pinned SPKI key hash rather than CA-signed hostnames,
     * allowing seamless operation over changing WireGuard/Tailscale/LAN IP addresses.
     */
    @SuppressLint("BadHostnameVerifier")
    fun createPinnedHostnameVerifier(): HostnameVerifier =
        HostnameVerifier { hostname, session ->
            !hostname.isNullOrBlank() && session != null && !session.peerCertificates.isNullOrEmpty()
        }

    fun normalizePin(pin: String): String {
        val trimmed = pin.trim()
        return when {
            trimmed.isBlank() -> ""
            trimmed.startsWith("sha256/", ignoreCase = true) -> "sha256/" + trimmed.substring(7)
            else -> "sha256/$trimmed"
        }
    }

    fun sha256Hex(input: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun buildCanonicalSignaturePayload(
        method: String,
        path: String,
        peerId: String,
        timestamp: Long,
        nonce: String,
        keyVersion: Int,
        bodyBytes: ByteArray,
    ): String {
        val bodyHash = sha256Hex(bodyBytes)
        return "${method.uppercase()}\n$path\n$peerId\n$timestamp\n$nonce\n$keyVersion\n$bodyHash"
    }

    fun signHmacSha256(
        secret: String,
        canonicalPayload: String,
    ): String {
        val mac = Mac.getInstance("HmacSHA256")
        val keyBytes = deriveDomainKey(secret, "zophop-p2p-hmac-v1")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        val signature = mac.doFinal(canonicalPayload.toByteArray(StandardCharsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(signature)
    }

    fun verifyHmacWithRotation(
        signature: String,
        canonicalPayload: String,
        primarySecret: String,
        previousSecret: String = "",
    ): Boolean {
        if (signature.isBlank()) return false
        val primaryMatches =
            primarySecret.isNotBlank() &&
                constantTimeEquals(signature, signHmacSha256(primarySecret, canonicalPayload))
        val previousMatches =
            previousSecret.isNotBlank() &&
                constantTimeEquals(signature, signHmacSha256(previousSecret, canonicalPayload))
        return primaryMatches || previousMatches
    }

    fun isTimestampFresh(
        timestampMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = abs(nowMs - timestampMs) <= CLOCK_SKEW_TOLERANCE_MS

    fun encryptE2eePayload(
        plaintext: String,
        secret: String,
    ): String {
        val keyBytes = deriveDomainKey(secret, "zophop-p2p-e2ee-v1")
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + cipherBytes.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
        return E2EE_PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    fun decryptE2eePayload(
        encrypted: String,
        primarySecret: String,
        previousSecret: String = "",
    ): String? {
        if (!encrypted.startsWith(E2EE_PREFIX)) return null
        val combined = runCatching { Base64.getDecoder().decode(encrypted.removePrefix(E2EE_PREFIX)) }.getOrNull()
            ?: return null
        if (combined.size <= GCM_IV_BYTES) return null
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val cipherBytes = combined.copyOfRange(GCM_IV_BYTES, combined.size)

        return tryDecryptWithSecret(iv, cipherBytes, primarySecret)
            ?: if (previousSecret.isNotBlank()) tryDecryptWithSecret(iv, cipherBytes, previousSecret) else null
    }

    private fun tryDecryptWithSecret(
        iv: ByteArray,
        cipherBytes: ByteArray,
        secret: String,
    ): String? {
        if (secret.isBlank()) return null
        return runCatching {
            val keyBytes = deriveDomainKey(secret, "zophop-p2p-e2ee-v1")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun derivePinPairingSecret(
        shortPinCode: String,
        targetPeerId: String,
        targetPinSha256: String,
    ): String {
        val salt =
            "zophop-pin-pair-v2:${targetPeerId.trim()}:${normalizePin(targetPinSha256)}"
                .toByteArray(StandardCharsets.UTF_8)
        val pinChars = shortPinCode.trim().toCharArray()
        val spec = PBEKeySpec(pinChars, salt, PIN_PBKDF2_ITERATIONS, 256)
        var derivedBytes: ByteArray? = null
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            derivedBytes = factory.generateSecret(spec).encoded
            Base64.getUrlEncoder().withoutPadding().encodeToString(derivedBytes)
        } finally {
            spec.clearPassword()
            pinChars.fill('\u0000')
            derivedBytes?.fill(0)
        }
    }

    private const val PIN_PBKDF2_ITERATIONS = 100_000

    private fun deriveDomainKey(
        secret: String,
        context: String,
    ): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(context.toByteArray(StandardCharsets.UTF_8))
        md.update(':'.code.toByte())
        md.update(secret.toByteArray(StandardCharsets.UTF_8))
        return md.digest()
    }

    fun constantTimeEquals(
        a: String,
        b: String,
    ): Boolean = MessageDigest.isEqual(a.toByteArray(StandardCharsets.UTF_8), b.toByteArray(StandardCharsets.UTF_8))
}

class NonceReplayCache(
    private val ttlMs: Long = 360_000L,
    private val maxEntries: Int = 16_384,
) {
    private val seenNonces = ConcurrentHashMap<String, Long>()

    fun recordIfFresh(
        peerId: String,
        nonce: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (peerId.isBlank() || nonce.isBlank()) return false
        evictIfNeeded(peerId, nowMs)
        val key = "$peerId:$nonce"
        val existing = seenNonces.putIfAbsent(key, nowMs)
        return existing == null
    }

    private fun evictIfNeeded(
        peerId: String,
        nowMs: Long,
    ) {
        seenNonces.entries.removeIf { nowMs - it.value > ttlMs }
        val perPeerLimit = (maxEntries / 2).coerceAtLeast(1)
        val peerPrefix = "$peerId:"
        val peerEntries = seenNonces.entries.filter { it.key.startsWith(peerPrefix) }
        if (peerEntries.size >= perPeerLimit) {
            val overflow = peerEntries.size - perPeerLimit + 1
            peerEntries
                .sortedBy { it.value }
                .take(overflow)
                .forEach { seenNonces.remove(it.key) }
        }
        if (seenNonces.size >= maxEntries) {
            val overflow = seenNonces.size - (maxEntries / 2)
            seenNonces.entries
                .sortedBy { it.value }
                .take(overflow)
                .forEach { seenNonces.remove(it.key) }
        }
    }
}
