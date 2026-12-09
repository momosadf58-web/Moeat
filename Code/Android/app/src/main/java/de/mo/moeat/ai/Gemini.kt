package de.mo.moeat.ai

import de.mo.moeat.data.Store
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

private val models = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.8-flash", "gemini-3.6-flash")
internal const val modelsEndpoint = "https://generativelanguage.googleapis.com/v1beta/models"

internal class Gemini(private val store: Store) {
    val hasKey: Boolean get() = !store.loadGeminiKey().isNullOrBlank()

    suspend fun testKey(): Boolean = try {
        val result = generate(
            "Gib ok=true zurück.", objectSchema("ok" to schema("BOOLEAN")),
        )
        result.obj()?.get("ok")?.primitive()?.booleanOrNull == true
    } catch (error: AiException) {
        if (error.failure != AiFailure.NO_KEY) throw error
        false
    }

    suspend fun generate(
        prompt: String,
        responseSchema: JsonObject,
        photos: List<ByteArray> = emptyList(),
        useUrlContext: Boolean = false,
    ): JsonElement = withinNetworkDeadline { remaining ->
        val key = store.loadGeminiKey()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw AiException(AiFailure.NO_KEY, "Hinterlege im Profil einen Gemini-Schlüssel.")
        val parts = buildJsonArray {
            add(buildJsonObject { put("text", prompt) })
            // Photos arrive as upright JPEGs with at most 1600 px from photoJpeg.
            for (photo in photos) add(buildJsonObject {
                putJsonObject("inline_data") {
                    put("mime_type", "image/jpeg")
                    put("data", Base64.getEncoder().encodeToString(photo))
                }
            })
        }
        val body = buildJsonObject {
            putJsonArray("contents") { add(buildJsonObject { put("parts", parts) }) }
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("responseSchema", responseSchema)
            }
            if (useUrlContext) putJsonArray("tools") {
                add(buildJsonObject { putJsonObject("url_context") {} })
            }
        }.toString().toByteArray(Charsets.UTF_8)

        var quota = false
        var unreachable = false
        var badResponse = false
        for (model in models) {
            val connection = URL("$modelsEndpoint/$model:generateContent").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = remaining().coerceAtMost(10_000)
                connection.readTimeout = remaining()
                connection.instanceFollowRedirects = false
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("x-goog-api-key", key)
                connection.outputStream.use { it.write(body) }
                connection.readTimeout = remaining()
                when (connection.responseCode) {
                    200 -> {
                        val response = connection.inputStream.use { it.readBounded(2_000_000, remaining) }
                        parseGeminiResponse(response.toString(Charsets.UTF_8))?.let { return@withinNetworkDeadline it }
                        badResponse = true
                    }
                    401, 403 -> throw rejectedKey()
                    400 -> {
                        val error = connection.errorStream?.use { it.readBounded(64_000, remaining) }
                            ?.toString(Charsets.UTF_8)
                        if (invalidKey(error)) throw rejectedKey()
                        if (!useUrlContext) throw invalidResponse()
                        badResponse = true
                    }
                    429 -> quota = true
                    404, in 500..599 -> unreachable = true
                    else -> throw AiException(AiFailure.NETWORK, "Gemini-Anfrage fehlgeschlagen.")
                }
            } finally {
                connection.disconnect()
            }
        }
        when {
            badResponse -> throw invalidResponse()
            quota -> throw AiException(AiFailure.QUOTA, "Das Gemini-Kontingent ist ausgeschöpft. Versuche es später erneut.")
            unreachable -> throw AiException(AiFailure.NETWORK, "Die Gemini-Modelle sind derzeit nicht erreichbar.")
            else -> throw invalidResponse()
        }
    }
}

internal fun parseGeminiResponse(body: String): JsonElement? {
    val response = parseJson(body)?.obj() ?: return null
    val block = response["promptFeedback"]?.obj()?.text("blockReason")
    if (!block.isNullOrBlank() && block != "BLOCK_REASON_UNSPECIFIED") return null
    val candidate = response["candidates"]?.array()?.firstOrNull()?.obj() ?: return null
    if (candidate.text("finishReason") !in setOf("", "FINISH_REASON_UNSPECIFIED", "STOP")) return null
    val parts = candidate["content"]?.obj()?.get("parts")?.array() ?: return null
    val content = parts.mapNotNull { it.obj() }
        .filter { it["thought"]?.primitive()?.booleanOrNull != true }
        .joinToString("") { it.text("text", trim = false) }
        .trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    return parseJson(content)?.takeIf { it is JsonObject || it is JsonArray }
}

private fun invalidKey(body: String?): Boolean {
    val error = body?.let(::parseJson)?.obj()?.get("error")?.obj() ?: return false
    return error.text("status") == "API_KEY_INVALID" ||
        error["details"]?.array()?.any { it.obj()?.text("reason") == "API_KEY_INVALID" } == true
}

private fun rejectedKey() = AiException(AiFailure.NO_KEY, "Gemini hat den Schlüssel abgelehnt. Prüfe ihn im Profil.")

internal fun invalidResponse() = AiException(AiFailure.INVALID_RESPONSE, "Die Antwort von Gemini ist unvollständig oder ungültig.")

internal suspend fun <T : Any> withinNetworkDeadline(block: (() -> Int) -> T): T {
    val deadline = System.nanoTime() + 30_000_000_000L
    fun timedOut() = AiException(AiFailure.TIMEOUT, "Die Anfrage hat länger als 30 Sekunden gedauert.")
    fun remaining(): Int {
        val millis = (deadline - System.nanoTime()) / 1_000_000
        if (millis <= 0) throw timedOut()
        return millis.toInt()
    }
    // URLConnection can block during writes and DNS even after the coroutine is cancelled.
    // Let the caller time out independently. Socket timeouts and the deadline bound subsequent I/O.
    return withTimeoutOrNull(30_000) {
        suspendCancellableCoroutine { continuation ->
            Dispatchers.IO.dispatch(continuation.context, Runnable {
                if (!continuation.isActive) return@Runnable
                val result = runCatching {
                    try {
                        block(::remaining)
                    } catch (_: SocketTimeoutException) {
                        throw timedOut()
                    } catch (_: IOException) {
                        throw AiException(AiFailure.NETWORK, "Die Verbindung ist fehlgeschlagen.")
                    }
                }
                continuation.resumeWith(result)
            })
        }
    } ?: throw timedOut()
}

internal fun java.io.InputStream.readBounded(limit: Int, remaining: () -> Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8_192)
    while (true) {
        remaining()
        val count = read(buffer, 0, minOf(buffer.size, limit - output.size() + 1))
        if (count < 0) return output.toByteArray()
        if (output.size() + count > limit) throw IOException("Antwort zu groß.")
        output.write(buffer, 0, count)
    }
}

internal fun parseJson(text: String): JsonElement? =
    try { Json.parseToJsonElement(text) } catch (_: IllegalArgumentException) { null }

internal fun JsonElement.obj() = this as? JsonObject
internal fun JsonElement.array() = this as? JsonArray
internal fun JsonElement.primitive() = (this as? JsonPrimitive)?.takeUnless { it == JsonNull }
internal fun JsonObject.text(key: String, trim: Boolean = true): String =
    this[key]?.primitive()?.takeIf { it.isString }?.content.orEmpty().let { if (trim) it.trim() else it }

internal fun schema(type: String) = buildJsonObject { put("type", type) }

internal fun arraySchema(items: JsonObject) = buildJsonObject {
    put("type", "ARRAY")
    put("items", items)
}

internal fun objectSchema(vararg fields: Pair<String, JsonObject>, required: List<String> = fields.map { it.first }) =
    buildJsonObject {
        put("type", "OBJECT")
        put("properties", JsonObject(fields.toMap()))
        put("required", JsonArray(required.map(::JsonPrimitive)))
    }
