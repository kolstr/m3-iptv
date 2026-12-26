package com.kolstr.m3iptv.data

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class XtreamException(
    message: String,
    val kind: Kind = Kind.General,
    cause: Throwable? = null,
) : Exception(message, cause) {
    enum class Kind { Auth, Network, Server, Parsing, General }
}

fun Throwable.userMessage(): String = when (this) {
    is XtreamException -> message ?: "Something went wrong"
    is UnknownHostException, is ConnectException, is SocketTimeoutException ->
        "Could not reach the server. Check the URL and your connection."
    is IOException -> "Network error. Check your connection and try again."
    is IllegalArgumentException -> message ?: "Invalid input"
    else -> "Something went wrong"
}

data class AccountInfo(
    val username: String?,
    val status: String?,
    val isTrial: Boolean,
)

data class CategoryInfo(
    val id: String,
    val name: String,
)

data class LiveStreamInfo(
    val streamId: Int,
    val name: String,
    val icon: String?,
    val epgChannelId: String?,
    val categoryId: String,
)

object XtreamUrls {
    fun normalizeServerUrl(raw: String): String {
        var url = raw.trim()
        if (url.isEmpty()) return url
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            url = "http://$url"
        }
        return url.trimEnd('/')
    }

    fun isValidServerUrl(raw: String): Boolean {
        val url = normalizeServerUrl(raw)
        return url.isNotEmpty() && url.toHttpUrlOrNull() != null
    }

    fun apiUrl(
        serverUrl: String,
        username: String,
        password: String,
        action: String? = null,
        params: Map<String, String> = emptyMap(),
    ): String {
        val builder = StringBuilder(normalizeServerUrl(serverUrl))
            .append("/player_api.php?username=").append(encodeQuery(username))
            .append("&password=").append(encodeQuery(password))
        if (action != null) {
            builder.append("&action=").append(encodeQuery(action))
        }
        params.forEach { (key, value) ->
            builder.append('&').append(encodeQuery(key)).append('=').append(encodeQuery(value))
        }
        return builder.toString()
    }

    fun streamUrl(playlist: Playlist, streamId: Int, hls: Boolean = true): String {
        val extension = if (hls) "m3u8" else "ts"
        return "${normalizeServerUrl(playlist.serverUrl)}/live/${encodePathSegment(playlist.username)}/" +
            "${encodePathSegment(playlist.password)}/$streamId.$extension"
    }

    fun derivePlaylistName(serverUrl: String): String {
        val parsed = normalizeServerUrl(serverUrl).toHttpUrlOrNull() ?: return serverUrl.trim()
        val host = parsed.host.removePrefix("www.")
        val isDefaultPort = parsed.port == 80 || parsed.port == 443
        return if (isDefaultPort) host else "$host:${parsed.port}"
    }

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun encodePathSegment(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}

class XtreamApi(
    private val client: OkHttpClient,
) {
    suspend fun verifyCredentials(serverUrl: String, username: String, password: String): AccountInfo =
        XtreamParser.parseAccount(get(XtreamUrls.apiUrl(serverUrl, username, password)))

    suspend fun fetchLiveCategories(playlist: Playlist): List<CategoryInfo> =
        XtreamParser.parseCategories(
            get(
                XtreamUrls.apiUrl(
                    playlist.serverUrl,
                    playlist.username,
                    playlist.password,
                    action = "get_live_categories",
                ),
            ),
        )

    suspend fun fetchLiveStreams(playlist: Playlist): List<LiveStreamInfo> =
        XtreamParser.parseStreams(
            get(
                XtreamUrls.apiUrl(
                    playlist.serverUrl,
                    playlist.username,
                    playlist.password,
                    action = "get_live_streams",
                ),
            ),
        )

    suspend fun fetchShortEpg(playlist: Playlist, streamId: Int, limit: Int = 4): List<EpgListing> =
        XtreamParser.parseEpg(
            get(
                XtreamUrls.apiUrl(
                    playlist.serverUrl,
                    playlist.username,
                    playlist.password,
                    action = "get_short_epg",
                    params = mapOf("stream_id" to streamId.toString(), "limit" to limit.toString()),
                ),
            ),
        )

    private suspend fun get(url: String): String {
        val httpUrl = url.toHttpUrlOrNull()
            ?: throw XtreamException("Invalid server URL", XtreamException.Kind.Server)
        val request = Request.Builder()
            .url(httpUrl)
            .header("User-Agent", "M3IPTV/1.0 (Android)")
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            XtreamException(
                                "Could not reach the server. Check the URL and your connection.",
                                XtreamException.Kind.Network,
                                e,
                            ),
                        )
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { r ->
                        if (r.code == 401 || r.code == 403) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    XtreamException("Invalid username or password", XtreamException.Kind.Auth),
                                )
                            }
                            return
                        }
                        if (!r.isSuccessful) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    XtreamException("Server returned HTTP ${r.code}", XtreamException.Kind.Server),
                                )
                            }
                            return
                        }
                        val body = runCatching { r.body.string() }.getOrElse {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    XtreamException("Could not read the server response", XtreamException.Kind.Server, it),
                                )
                            }
                            return
                        }
                        if (continuation.isActive) continuation.resume(body)
                    }
                }
            })
        }
    }
}

object XtreamParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseAccount(body: String): AccountInfo {
        val root = parseElement(body) as? JsonObject
            ?: throw XtreamException("Unexpected response from the server", XtreamException.Kind.Parsing)
        val userInfo = root["user_info"] as? JsonObject
            ?: throw XtreamException("Unexpected response from the server", XtreamException.Kind.Parsing)
        val auth = userInfo["auth"]?.let(::asBool) ?: true
        if (!auth) {
            throw XtreamException("Invalid username or password", XtreamException.Kind.Auth)
        }
        val status = userInfo["status"]?.asText()
        if (status != null && !status.equals("Active", ignoreCase = true) && !status.equals("Trial", ignoreCase = true)) {
            throw XtreamException("Account is $status", XtreamException.Kind.Auth)
        }
        return AccountInfo(
            username = userInfo["username"]?.asText(),
            status = status,
            isTrial = userInfo["is_trial"]?.let(::asBool) ?: false,
        )
    }

    fun parseCategories(body: String): List<CategoryInfo> {
        val root = parseElement(body)
        if (root is JsonNull) return emptyList()
        if (root !is JsonArray) {
            throwFailure(root)
        }
        return root.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj["category_id"]?.asText() ?: return@mapNotNull null
            val name = obj["category_name"]?.asText() ?: id
            CategoryInfo(id, name)
        }.distinctBy { it.id }
    }

    fun parseStreams(body: String): List<LiveStreamInfo> {
        val root = parseElement(body)
        if (root is JsonNull) return emptyList()
        if (root !is JsonArray) {
            throwFailure(root)
        }
        return root.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val streamId = obj["stream_id"]?.asInt() ?: return@mapNotNull null
            val name = obj["name"]?.asText() ?: return@mapNotNull null
            val icon = obj["stream_icon"]?.asText()
                ?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            val epgChannelId = obj["epg_channel_id"]?.asText()
            val categoryId = obj["category_id"]?.asText().orEmpty()
            LiveStreamInfo(streamId, name, icon, epgChannelId, categoryId)
        }
    }

    fun parseEpg(body: String): List<EpgListing> {
        val root = parseElement(body) as? JsonObject ?: return emptyList()
        val listings = root["epg_listings"] as? JsonArray ?: return emptyList()
        return listings.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val start = parseEpgEpoch(obj["start_timestamp"]?.asText())
                ?: parseEpgEpoch(obj["start"]?.asText())
                ?: return@mapNotNull null
            val stop = parseEpgEpoch(obj["stop_timestamp"]?.asText())
                ?: parseEpgEpoch(obj["end"]?.asText())
                ?: parseEpgEpoch(obj["stop"]?.asText())
                ?: return@mapNotNull null
            if (stop <= start) return@mapNotNull null
            val title = decodeEpgText(obj["title"]?.asText()) ?: "No title"
            val description = decodeEpgText(obj["description"]?.asText())
            val nowPlaying = obj["now_playing"]?.let(::asBool) ?: false
            EpgListing(EpgProgram(title, description, start, stop), nowPlaying)
        }
    }

    private fun parseElement(body: String): JsonElement {
        val cleaned = body.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return runCatching { json.parseToJsonElement(cleaned) }.getOrElse {
            throw XtreamException("Unexpected response from the server", XtreamException.Kind.Parsing, it)
        }
    }

    private fun throwFailure(root: JsonElement): Nothing {
        if (root is JsonObject) {
            val userInfo = root["user_info"] as? JsonObject
            val auth = userInfo?.get("auth")?.let(::asBool)
            if (auth == false) {
                throw XtreamException("Invalid username or password", XtreamException.Kind.Auth)
            }
            val error = root["error"]?.asText()
            if (error != null) {
                throw XtreamException(error, XtreamException.Kind.Server)
            }
        }
        throw XtreamException("Unexpected response from the server", XtreamException.Kind.Parsing)
    }

    private fun JsonElement?.asText(): String? {
        val primitive = this as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        return primitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun JsonElement?.asInt(): Int? {
        val text = asText() ?: return null
        return text.toIntOrNull() ?: text.toDoubleOrNull()?.toInt()
    }

    private fun asBool(element: JsonElement?): Boolean {
        val primitive = element as? JsonPrimitive ?: return false
        if (primitive is JsonNull) return false
        val content = primitive.contentOrNull ?: return false
        return content == "1" || content.equals("true", ignoreCase = true)
    }
}

const val UNCATEGORIZED_ID = "__uncategorized__"

fun buildCatalog(categories: List<CategoryInfo>, streams: List<LiveStreamInfo>, fetchedAt: Long): LiveCatalog {
    val streamsByCategory = streams.groupBy { it.categoryId }
    val knownIds = categories.map { it.id }.toSet()

    val liveCategories = categories.mapNotNull { category ->
        val channels = streamsByCategory[category.id].orEmpty()
            .distinctBy { it.streamId }
            .map { it.toLiveChannel(category.id) }
        if (channels.isEmpty()) null else LiveCategory(category.id, category.name, channels)
    }

    val orphans = streams
        .filter { it.categoryId !in knownIds }
        .distinctBy { it.streamId }
        .map { it.toLiveChannel(UNCATEGORIZED_ID) }
    val allCategories = if (orphans.isEmpty()) {
        liveCategories
    } else {
        liveCategories + LiveCategory(UNCATEGORIZED_ID, "Other channels", orphans)
    }
    return LiveCatalog(allCategories, fetchedAt)
}

private fun LiveStreamInfo.toLiveChannel(categoryId: String) = LiveChannel(
    streamId = streamId,
    name = name,
    icon = icon,
    epgChannelId = epgChannelId,
    categoryId = categoryId,
)
