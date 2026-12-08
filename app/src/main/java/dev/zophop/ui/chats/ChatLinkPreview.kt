package dev.zophop.ui.chats

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val MAX_MEMORY_CACHE_ENTRIES = 120
private const val MAX_HTML_BYTES = 131_072
private const val MAX_IMAGE_BYTES = 524_288
private const val MAX_THUMBNAIL_DIM_PX = 256
private const val DISK_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
private const val CONNECT_TIMEOUT_SECONDS = 4L
private const val READ_TIMEOUT_SECONDS = 5L
private const val CGNAT_OCTET_MIN = 64
private const val CGNAT_OCTET_MAX = 127
private const val RFC1918_172_MIN = 16
private const val RFC1918_172_MAX = 31

private val META_TAG_REGEX = Regex("(?is)<meta\\s+([^>]+?)/?>")
private val LINK_TAG_REGEX = Regex("(?is)<link\\s+([^>]+?)/?>")
private val ATTR_REGEX = Regex("(?is)([a-zA-Z0-9_:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))")
private val TITLE_TAG_REGEX = Regex("(?is)<title[^>]*>(.*?)</title>")
private val HEAD_END_REGEX = Regex("(?is)</head>")
private val WHITESPACE_COLLAPSE_REGEX = Regex("\\s+")
private val NUMERIC_HTML_ENTITY_REGEX = Regex("&#(x?[0-9a-fA-F]+);")

data class ChatLinkPreview(
    val url: String,
    val host: String,
    val title: String,
    val description: String = "",
    val siteName: String = "",
    val imageUrl: String = "",
    val thumbnail: ImageBitmap? = null,
)

@Serializable
private data class CachedLinkPreviewDiskEntry(
    val url: String,
    val host: String,
    val title: String,
    val description: String = "",
    val siteName: String = "",
    val imageUrl: String = "",
    val hasThumbnail: Boolean = false,
    val cachedAtMs: Long = 0L,
)

private data class MemoryPreviewSlot(
    val preview: ChatLinkPreview?,
)

internal class ChatLinkPreviewRepository(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val httpClient: OkHttpClient = defaultPreviewClient(),
) {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    private val memoryCache = LruCache<String, MemoryPreviewSlot>(MAX_MEMORY_CACHE_ENTRIES)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ChatLinkPreview?>>()

    fun getCachedPreview(url: String): ChatLinkPreview? =
        synchronized(memoryCache) {
            memoryCache.get(url)?.preview
        }

    suspend fun getOrFetchPreview(
        context: Context,
        rawUrl: String,
    ): ChatLinkPreview? {
        val normalizedUrl = rawUrl.trim()
        val cachedSlot =
            if (isPublicPreviewableUrl(normalizedUrl)) {
                synchronized(memoryCache) { memoryCache.get(normalizedUrl) }
            } else {
                MemoryPreviewSlot(null)
            }
        return if (cachedSlot != null) {
            cachedSlot.preview
        } else {
            fetchWithInFlightDedup(context, normalizedUrl)
        }
    }

    private suspend fun fetchWithInFlightDedup(
        context: Context,
        normalizedUrl: String,
    ): ChatLinkPreview? {
        val createdDeferred = CompletableDeferred<ChatLinkPreview?>()
        val existingDeferred = inFlight.putIfAbsent(normalizedUrl, createdDeferred)
        if (existingDeferred != null) {
            return existingDeferred.await()
        }
        return try {
            val resolved =
                withContext(ioDispatcher) {
                    loadFromDiskCache(context, normalizedUrl)
                        ?: fetchAndCachePreview(context, normalizedUrl)
                }
            synchronized(memoryCache) {
                memoryCache.put(normalizedUrl, MemoryPreviewSlot(resolved))
            }
            createdDeferred.complete(resolved)
            resolved
        } catch (_: Throwable) {
            synchronized(memoryCache) {
                memoryCache.put(normalizedUrl, MemoryPreviewSlot(null))
            }
            createdDeferred.complete(null)
            null
        } finally {
            inFlight.remove(normalizedUrl, createdDeferred)
        }
    }

    private fun fetchAndCachePreview(
        context: Context,
        url: String,
    ): ChatLinkPreview? {
        val htmlRequest =
            Request
                .Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36",
                ).header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                .build()

        val parsed =
            httpClient.newCall(htmlRequest).execute().use { response ->
                val finalUrl = response.request.url.toString()
                val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                val looksLikeHtml =
                    contentType.isBlank() ||
                        contentType.contains("text/html") ||
                        contentType.contains("application/xhtml")
                if (response.isSuccessful && isPublicPreviewableUrl(finalUrl) && looksLikeHtml) {
                    val htmlHead = readBoundedHtmlHead(response.body.byteStream())
                    parseLinkPreviewHtml(finalUrl, htmlHead)
                } else {
                    null
                }
            } ?: return null

        val thumbnailBytes =
            if (parsed.imageUrl.isNotBlank() && isPublicPreviewableUrl(parsed.imageUrl)) {
                fetchThumbnailBytes(parsed.imageUrl)
            } else {
                null
            }
        val thumbnailBitmap = thumbnailBytes?.let(::decodeSampledThumbnail)
        val result = parsed.copy(url = url, thumbnail = thumbnailBitmap)
        saveToDiskCache(context, url, result, thumbnailBytes)
        return result
    }

    private fun readBoundedHtmlHead(stream: java.io.InputStream): String {
        val buffer = ByteArray(4096)
        val collected = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < MAX_HTML_BYTES) {
            val read = stream.read(buffer, 0, minOf(buffer.size, MAX_HTML_BYTES - total))
            if (read <= 0) break
            collected.write(buffer, 0, read)
            total += read
            val current = collected.toString(Charsets.UTF_8.name())
            if (HEAD_END_REGEX.containsMatchIn(current)) {
                return current
            }
        }
        return collected.toString(Charsets.UTF_8.name())
    }

    private fun fetchThumbnailBytes(imageUrl: String): ByteArray? =
        runCatching {
            val req = Request.Builder().url(imageUrl).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful || !isPublicPreviewableUrl(resp.request.url.toString())) return@use null
                val type = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (type.isNotBlank() && !type.startsWith("image/")) return@use null
                val stream = resp.body.byteStream()
                val buffer = ByteArray(4096)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_IMAGE_BYTES) return@use null
                    out.write(buffer, 0, read)
                }
                out.toByteArray().takeIf { it.isNotEmpty() }
            }
        }.getOrNull()

    private fun loadFromDiskCache(
        context: Context,
        url: String,
    ): ChatLinkPreview? =
        runCatching {
            val dir = cacheDirectory(context)
            val key = sha256Hex(url)
            val metaFile = File(dir, "$key.json")
            if (!metaFile.exists()) return null
            val entry = json.decodeFromString<CachedLinkPreviewDiskEntry>(metaFile.readText())
            if (System.currentTimeMillis() - entry.cachedAtMs > DISK_CACHE_TTL_MS) {
                metaFile.delete()
                File(dir, "$key.img").delete()
                return null
            }
            val imgFile = File(dir, "$key.img")
            val thumbnail =
                if (entry.hasThumbnail && imgFile.exists()) {
                    decodeSampledThumbnail(imgFile.readBytes())
                } else {
                    null
                }
            ChatLinkPreview(
                url = url,
                host = entry.host,
                title = entry.title,
                description = entry.description,
                siteName = entry.siteName,
                imageUrl = entry.imageUrl,
                thumbnail = thumbnail,
            )
        }.getOrNull()

    private fun saveToDiskCache(
        context: Context,
        url: String,
        preview: ChatLinkPreview,
        thumbnailBytes: ByteArray?,
    ) {
        runCatching {
            val dir = cacheDirectory(context)
            val key = sha256Hex(url)
            val imgFile = File(dir, "$key.img")
            val wroteThumb =
                if (thumbnailBytes != null && preview.thumbnail != null) {
                    imgFile.writeBytes(thumbnailBytes)
                    true
                } else {
                    imgFile.delete()
                    false
                }
            val entry =
                CachedLinkPreviewDiskEntry(
                    url = url,
                    host = preview.host,
                    title = preview.title,
                    description = preview.description,
                    siteName = preview.siteName,
                    imageUrl = preview.imageUrl,
                    hasThumbnail = wroteThumb,
                    cachedAtMs = System.currentTimeMillis(),
                )
            File(dir, "$key.json").writeText(json.encodeToString(entry))
        }
    }

    private fun cacheDirectory(context: Context): File =
        File(context.cacheDir, "link_previews").apply {
            if (!exists()) mkdirs()
        }

    companion object {
        val shared = ChatLinkPreviewRepository()

        private fun defaultPreviewClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .dns(createPublicPreviewDns())
                .addNetworkInterceptor(createPublicPreviewNetworkInterceptor())
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

        private fun createPublicPreviewDns(): Dns =
            Dns { hostname ->
                if (!isPublicPreviewableHostname(hostname)) {
                    throw IOException("Blocked non-public link preview host: $hostname")
                }
                val addresses = Dns.SYSTEM.lookup(hostname)
                if (addresses.isEmpty() || addresses.any(::isPrivateOrReservedAddress)) {
                    throw IOException("Blocked SSRF target address for link preview host: $hostname")
                }
                addresses
            }

        private fun createPublicPreviewNetworkInterceptor(): Interceptor =
            Interceptor { chain ->
                val request = chain.request()
                val urlString = request.url.toString()
                if (!isPublicPreviewableUrl(urlString)) {
                    throw IOException("Blocked non-public link preview redirect or target: ${request.url.host}")
                }
                val remoteAddr = chain.connection()?.socket()?.inetAddress
                if (remoteAddr != null && isPrivateOrReservedAddress(remoteAddr)) {
                    throw IOException("Blocked connection to private/reserved address for ${request.url.host}")
                }
                chain.proceed(request)
            }
    }
}

internal fun isPublicPreviewableUrl(rawUrl: String): Boolean {
    val httpUrl = rawUrl.trim().toHttpUrlOrNull() ?: return false
    val schemeOk = httpUrl.scheme == "http" || httpUrl.scheme == "https"
    val hasCredentials = httpUrl.username.isNotEmpty() || httpUrl.password.isNotEmpty()
    val host = httpUrl.host.lowercase(Locale.ROOT).trimEnd('.')
    if (!schemeOk || hasCredentials || !isPublicPreviewableHostname(host)) {
        return false
    }
    val parsedIp = parseNumericIpAddressOrNull(host)
    return parsedIp == null || !isPrivateOrReservedAddress(parsedIp)
}

private fun isPublicPreviewableHostname(rawHost: String): Boolean {
    val host = rawHost.trim().lowercase(Locale.ROOT).removePrefix("[").removeSuffix("]").trimEnd('.')
    val isReservedLocalHost =
        host.isBlank() ||
            host == "localhost" ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            host.endsWith(".localhost") ||
            host.endsWith(".lan") ||
            host.endsWith(".home.arpa")
    if (isReservedLocalHost || isObfuscatedNumericHostname(host)) {
        return false
    }
    val parsedIp = parseNumericIpAddressOrNull(host)
    return parsedIp == null || !isPrivateOrReservedAddress(parsedIp)
}

private fun isObfuscatedNumericHostname(host: String): Boolean {
    val isScalarDigits = host.all { it.isDigit() }
    val isHexScalar = host.startsWith("0x") && host.length > 2 && host.substring(2).all { it in '0'..'9' || it in 'a'..'f' }
    val parts = host.split('.')
    val hasOctalOrHexIpv4Parts =
        parts.size == 4 &&
            parts.any { part ->
                part.startsWith("0x") ||
                    (part.length > 1 && part.startsWith('0') && part.all { it.isDigit() })
            } &&
            parts.all { part ->
                part.isNotEmpty() &&
                    (part.all { it.isDigit() } || (part.startsWith("0x") && part.substring(2).all { it in '0'..'9' || it in 'a'..'f' }))
            }
    return isScalarDigits || isHexScalar || hasOctalOrHexIpv4Parts
}

private fun parseNumericIpAddressOrNull(host: String): InetAddress? {
    val clean = host.removePrefix("[").removeSuffix("]")
    val looksLikeIp =
        clean.all { it.isDigit() || it == '.' } || clean.contains(':')
    if (!looksLikeIp) return null
    return runCatching { InetAddress.getByName(clean) }.getOrNull()
}

private fun unwrapMappedAddress(addr: InetAddress): InetAddress {
    if (addr is Inet6Address) {
        val bytes = addr.address
        val isV4Mapped =
            bytes.size == 16 &&
                (0..9).all { bytes[it] == 0.toByte() } &&
                bytes[10] == 0xFF.toByte() &&
                bytes[11] == 0xFF.toByte()
        if (isV4Mapped) {
            return Inet4Address.getByAddress(bytes.copyOfRange(12, 16))
        }
    }
    return addr
}

private fun isPrivateOrReservedAddress(rawAddr: InetAddress): Boolean {
    val addr = unwrapMappedAddress(rawAddr)
    val baseRestricted =
        addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
    val protocolRestricted =
        when (addr) {
            is Inet6Address -> {
                val firstByte = addr.address.firstOrNull()?.toInt()?.and(0xFF) ?: 0
                (firstByte and 0xFE) == 0xFC
            }
            is Inet4Address -> {
                val bytes = addr.address
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                val isCgnat = b0 == 100 && b1 in CGNAT_OCTET_MIN..CGNAT_OCTET_MAX
                val isRfc1918 = b0 == 10 || (b0 == 172 && b1 in RFC1918_172_MIN..RFC1918_172_MAX) || (b0 == 192 && b1 == 168)
                val isLinkLocal = b0 == 169 && b1 == 254
                b0 == 0 || b0 >= 224 || isLinkLocal || isCgnat || isRfc1918
            }
            else -> false
        }
    return baseRestricted || protocolRestricted
}

internal fun parseLinkPreviewHtml(
    pageUrl: String,
    html: String,
): ChatLinkPreview? {
    val baseHttpUrl = pageUrl.toHttpUrlOrNull() ?: return null
    val metaMap = mutableMapOf<String, String>()
    for (match in META_TAG_REGEX.findAll(html)) {
        val attrs = parseHtmlAttributes(match.groupValues[1])
        val key =
            (attrs["property"] ?: attrs["name"] ?: attrs["itemprop"])
                ?.trim()
                ?.lowercase(Locale.ROOT)
                .orEmpty()
        val content = attrs["content"]?.let(::cleanHtmlText).orEmpty()
        if (key.isNotBlank() && content.isNotBlank() && key !in metaMap) {
            metaMap[key] = content
        }
    }

    val titleTag =
        TITLE_TAG_REGEX
            .find(html)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::cleanHtmlText)
            .orEmpty()

    val title =
        firstNonBlank(
            metaMap["og:title"],
            metaMap["twitter:title"],
            metaMap["title"],
            titleTag,
        )
    val description =
        firstNonBlank(
            metaMap["og:description"],
            metaMap["twitter:description"],
            metaMap["description"],
        )
    val siteName =
        firstNonBlank(
            metaMap["og:site_name"],
            metaMap["application-name"],
        )
    val rawImage =
        firstNonBlank(
            metaMap["og:image:secure_url"],
            metaMap["og:image"],
            metaMap["twitter:image"],
            metaMap["twitter:image:src"],
            findIconHref(html),
        )
    val resolvedImageUrl =
        if (rawImage.isNotBlank()) {
            baseHttpUrl.resolve(rawImage)?.toString().orEmpty()
        } else {
            ""
        }

    if (title.isBlank() && description.isBlank() && resolvedImageUrl.isBlank()) {
        return null
    }
    val displayHost = baseHttpUrl.host.removePrefix("www.")
    return ChatLinkPreview(
        url = pageUrl,
        host = displayHost,
        title = title.ifBlank { displayHost },
        description = description,
        siteName = siteName,
        imageUrl = resolvedImageUrl,
    )
}

private fun findIconHref(html: String): String {
    for (match in LINK_TAG_REGEX.findAll(html)) {
        val attrs = parseHtmlAttributes(match.groupValues[1])
        val rel = attrs["rel"]?.lowercase(Locale.ROOT).orEmpty()
        if (rel.contains("apple-touch-icon") || rel == "icon" || rel == "shortcut icon") {
            val href = attrs["href"]?.trim().orEmpty()
            if (href.isNotBlank() && !href.startsWith("data:", ignoreCase = true)) {
                return href
            }
        }
    }
    return ""
}

private fun parseHtmlAttributes(attrText: String): Map<String, String> {
    val map = mutableMapOf<String, String>()
    for (match in ATTR_REGEX.findAll(attrText)) {
        val name = match.groupValues[1].lowercase(Locale.ROOT)
        val value =
            match.groupValues[2]
                .ifEmpty { match.groupValues[3] }
                .ifEmpty { match.groupValues[4] }
        map[name] = value
    }
    return map
}

private fun cleanHtmlText(raw: String): String {
    val decoded =
        raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
    val withNumeric =
        NUMERIC_HTML_ENTITY_REGEX.replace(decoded) { m ->
            val token = m.groupValues[1]
            val codePoint =
                if (token.startsWith("x", ignoreCase = true)) {
                    token.substring(1).toIntOrNull(16)
                } else {
                    token.toIntOrNull(10)
                }
            if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                m.value
            }
        }
    return withNumeric.replace(WHITESPACE_COLLAPSE_REGEX, " ").trim()
}

private fun firstNonBlank(vararg candidates: String?): String =
    candidates.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

private fun decodeSampledThumbnail(bytes: ByteArray): ImageBitmap? =
    runCatching {
        val boundsOpts =
            BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null
        var sampleSize = 1
        while ((boundsOpts.outWidth / sampleSize) > MAX_THUMBNAIL_DIM_PX * 2 ||
            (boundsOpts.outHeight / sampleSize) > MAX_THUMBNAIL_DIM_PX * 2
        ) {
            sampleSize *= 2
        }
        val decodeOpts =
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.asImageBitmap()
    }.getOrNull()

private fun sha256Hex(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}
