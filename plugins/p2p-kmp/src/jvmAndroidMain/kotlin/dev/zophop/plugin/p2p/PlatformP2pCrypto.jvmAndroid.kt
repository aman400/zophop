package dev.zophop.plugin.p2p

internal actual fun p2pGeneratePeerId(): String = P2pCrypto.generatePeerId()

internal actual fun p2pGenerateSelfSignedIdentity(peerId: String): GeneratedCertIdentity =
    P2pCrypto.generateSelfSignedIdentity(peerId)

internal actual fun p2pNormalizePin(pin: String): String = P2pCrypto.normalizePin(pin)

internal actual fun p2pSha256Hex(input: ByteArray): String = P2pCrypto.sha256Hex(input)
