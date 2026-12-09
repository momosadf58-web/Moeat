package de.mo.moeat.ai

import de.mo.moeat.data.Store
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/**
 * Food photos from Gemini for dishes without a photo. Image model names change often, so the app asks the API
 * which image model this key may use instead of hard-coding one. Returns null when there is no key, no image
 * model, no quota or any other problem: the dish then keeps its drawn plate. Nothing is retried in a loop.
 */
internal class FoodImages(private val store: Store) {
    private var model: String? = null
    private var looked = false

    suspend fun create(title: String): ByteArray? = withContext(Dispatchers.IO) {
        val key = store.loadGeminiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: return@withContext null
        val name = imageModel(key) ?: return@withContext null
        val prompt = "Appetizing, realistic food photograph of \"$title\", seen from directly above, served on a round " +
            "dark ceramic plate on a dark stone table, soft natural window light, shallow depth of field. " +
            "No text, no labels, no hands, no cutlery in the centre. Square image."
        val body = buildJsonObject {
            putJsonArray("contents") { add(buildJsonObject { putJsonArray("parts") { add(buildJsonObject { put("text", prompt) }) } }) }
            putJsonObject("generationConfig") { putJsonArray("responseModalities") { add("TEXT"); add("IMAGE") } }
        }.toString().toByteArray(Charsets.UTF_8)
        runCatching {
            val connection = URL("$modelsEndpoint/$name:generateContent").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 60_000
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("x-goog-api-key", key)
                connection.outputStream.use { it.write(body) }
                // No image quota (free tier has none): stop asking for the rest of this app session.
                if (connection.responseCode == 429) { model = null; return@runCatching null }
                if (connection.responseCode != 200) return@runCatching null
                val text = connection.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
                imageFrom(text)
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    /** The first model whose name mentions "image" and that supports generateContent; "flash" preferred. */
    private fun imageModel(key: String): String? {
        if (looked) return model
        looked = true
        model = runCatching {
            val connection = URL("$modelsEndpoint?pageSize=200").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("x-goog-api-key", key)
                if (connection.responseCode != 200) return@runCatching null
                val list = Json.parseToJsonElement(connection.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
                    .jsonObject["models"]?.jsonArray.orEmpty()
                list.mapNotNull { it as? JsonObject }
                    .filter { m ->
                        val id = m["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val methods = m["supportedGenerationMethods"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                        "image" in id && "generateContent" in methods
                    }
                    .map { it["name"]!!.jsonPrimitive.content.removePrefix("models/") }
                    .sortedBy { if ("flash" in it) 0 else 1 }
                    .firstOrNull()
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
        return model
    }
}

/** The first inline image of a generateContent response, decoded; null if the answer has none. */
internal fun imageFrom(response: String): ByteArray? {
    val candidates = runCatching { Json.parseToJsonElement(response).jsonObject["candidates"]?.jsonArray }.getOrNull() ?: return null
    for (candidate in candidates) {
        val parts = candidate.jsonObject["content"]?.jsonObject?.get("parts")?.jsonArray ?: continue
        for (part in parts) {
            val data = (part.jsonObject["inlineData"] ?: part.jsonObject["inline_data"])?.jsonObject ?: continue
            val base64 = data["data"]?.jsonPrimitive?.contentOrNull ?: continue
            return runCatching { Base64.getDecoder().decode(base64) }.getOrNull()
        }
    }
    return null
}
