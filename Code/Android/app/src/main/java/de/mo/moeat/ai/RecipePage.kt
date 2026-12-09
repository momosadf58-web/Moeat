package de.mo.moeat.ai

import de.mo.moeat.core.Nutrition
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.time.Duration
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.math.ceil

private const val pageLimit = 2 * 1024 * 1024
private val socialHosts = setOf("tiktok.com", "instagram.com", "facebook.com", "fb.watch", "fb.com")

internal fun URI.isSocial() = socialHosts.any { host.equals(it, true) || host.endsWith(".$it", true) }

internal fun recipeUri(url: String): URI? = runCatching {
    URI(url.trim()).takeIf { it.scheme?.lowercase() in setOf("http", "https") && it.host != null && it.userInfo == null }
}.getOrNull()

internal data class RecipePage(val url: URI, val html: String)

internal suspend fun loadRecipePage(url: URI): RecipePage = withinNetworkDeadline { remaining ->
    var current = url
    repeat(6) {
        // The app disallows cleartext traffic.
        if (current.scheme.equals("http", true)) current = URI("https:" + current.toString().substringAfter(':'))
        val connection = current.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = remaining().coerceAtMost(10_000)
            connection.readTimeout = remaining()
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
            connection.setRequestProperty("Accept", "text/html,application/xhtml+xml")
            // Some sites (lecker.de) send gzip even unasked; asking for it means we always unpack it ourselves.
            connection.setRequestProperty("Accept-Encoding", "gzip")
            when (connection.responseCode) {
                in 200..299 -> {
                    if (connection.contentLengthLong > pageLimit) throw IOException("Seite zu groß.")  // compressed size; unpacked is capped below
                    val charset = connection.contentType?.substringAfter("charset=", "")?.substringBefore(';')
                        ?.trim()?.trim('"', '\'')?.takeIf { it.isNotEmpty() }
                        ?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
                    val raw = connection.inputStream
                    val stream = if (connection.contentEncoding.equals("gzip", true)) java.util.zip.GZIPInputStream(raw) else raw
                    val html = stream.use { it.readBounded(pageLimit, remaining) }.toString(charset)
                    return@withinNetworkDeadline RecipePage(current, html)
                }
                301, 302, 303, 307, 308 -> {
                    val location = connection.getHeaderField("Location") ?: throw IOException("Weiterleitung ohne Ziel.")
                    current = runCatching { recipeUri(current.resolve(location).toString()) }.getOrNull()
                        ?: throw IOException("Ungültige Weiterleitung.")
                }
                else -> throw IOException("Seite nicht erreichbar.")
            }
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Zu viele Weiterleitungen.")
}

private val scriptTag = Regex("""(?is)<script\b([^>]*)>(.*?)</script\s*>""")
private val htmlTag = Regex("""(?s)<[^>]*>""")
private val entity = Regex("""&(#x[0-9a-f]+|#\d+|[a-z][a-z0-9]+);""", RegexOption.IGNORE_CASE)
private val entities = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
    "auml" to "ä", "ouml" to "ö", "uuml" to "ü", "Auml" to "Ä", "Ouml" to "Ö", "Uuml" to "Ü",
    "szlig" to "ß", "eacute" to "é", "frac12" to "½", "frac14" to "¼", "frac34" to "¾",
)
private val whitespace = Regex("""[\s\p{Z}]+""")

internal fun cleanHtml(html: String): String = htmlTag.replace(html, " ").let { text ->
    entity.replace(text) {
        val value = it.groupValues[1]
        val codePoint = when {
            value.startsWith("#x", true) -> value.drop(2).toIntOrNull(16)
            value.startsWith('#') -> value.drop(1).toIntOrNull()
            else -> null
        }
        if (codePoint != null && Character.isValidCodePoint(codePoint)) String(Character.toChars(codePoint))
        else entities[value] ?: it.value
    }.replace(whitespace, " ").trim()
}

private fun attribute(attributes: String, name: String): String? =
    Regex("""(?i)(?:^|\s)$name\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
        .find(attributes)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }

internal fun recipePageText(html: String): String {
    val metadata = Regex("""(?is)<meta\b([^>]*)>""").findAll(html).mapNotNull { match ->
        val attributes = match.groupValues[1]
        val name = attribute(attributes, "property") ?: attribute(attributes, "name")
        if (name?.lowercase() in setOf("og:title", "og:description", "description", "twitter:description")) {
            attribute(attributes, "content")?.let(::cleanHtml)
        } else null
    }.distinct().joinToString("\n")
    val body = cleanHtml(html.replace(Regex("""(?is)<(script|style)\b[^>]*>.*?</\1\s*>|<!--.*?-->"""), " "))
    return "$metadata\n$body".trim().take(20_000)
}

internal data class JsonLdRecipe(
    val name: String,
    val language: String?,
    val category: String,
    val cuisine: String,
    val servings: Int?,
    val prepMin: Int,
    val cookMin: Int,
    val ingredients: List<String>,
    val steps: List<String>,
    val nutrition: Nutrition?,
)

internal fun parseJsonLdRecipe(html: String): JsonLdRecipe? {
    val htmlLanguage = Regex("""(?is)<html\b([^>]*)>""").find(html)?.groupValues?.get(1)
        ?.let { attribute(it, "lang") }
    return scriptTag.findAll(html)
        .filter { attribute(it.groupValues[1], "type")?.substringBefore(';')?.trim().equals("application/ld+json", true) }
        .mapNotNull { parseJson(it.groupValues[2].trim().removePrefix("\uFEFF")) }
        .flatMap(::recipeNodes)
        .mapNotNull { parseRecipeNode(it, htmlLanguage) }
        .firstOrNull()
}

private fun recipeNodes(value: JsonElement?): Sequence<JsonObject> = sequence {
    when (value) {
        is JsonArray -> value.forEach { yieldAll(recipeNodes(it)) }
        is JsonObject -> {
            if (strings(value["@type"]).any { it.substringAfterLast('/').substringAfterLast(':') == "Recipe" }) yield(value)
            yieldAll(recipeNodes(value["@graph"]))
        }
        else -> Unit
    }
}

private fun parseRecipeNode(node: JsonObject, htmlLanguage: String?): JsonLdRecipe? {
    val name = cleanHtml(node.text("name"))
    val ingredients = strings(node["recipeIngredient"]).map(::cleanHtml).filter(String::isNotBlank)
    val steps = recipeSteps(node["recipeInstructions"])
    if (name.isBlank() || ingredients.isEmpty() || steps.isEmpty()) return null
    val servings = strings(node["recipeYield"]).asSequence()
        .mapNotNull {
            Regex("""(?:^\s*|(?:serves|für|makes)\s+)(\d+)""", RegexOption.IGNORE_CASE)
                .find(it)?.groupValues?.get(1)?.toIntOrNull()
        }
        .firstOrNull { it > 0 }
    val prep = durationMinutes(node.text("prepTime"))
    val cook = durationMinutes(node.text("cookTime"))
    val total = durationMinutes(node.text("totalTime"))
    return JsonLdRecipe(
        name, node.text("inLanguage").ifBlank { htmlLanguage.orEmpty() }.ifBlank { null },
        strings(node["recipeCategory"]).joinToString(", "), strings(node["recipeCuisine"]).joinToString(", "),
        servings, prep ?: if (cook != null && total != null) (total - cook).coerceAtLeast(0) else 0,
        cook ?: ((total ?: 0) - (prep ?: 0)).coerceAtLeast(0),
        ingredients, steps, node["nutrition"]?.obj()?.let(::parseNutrition),
    )
}

internal fun durationMinutes(value: String): Int? {
    val seconds = runCatching { Duration.parse(value).toMillis() / 1000.0 }.getOrNull() ?: return null
    return ceil(seconds / 60).takeIf { it in 0.0..Int.MAX_VALUE.toDouble() }?.toInt()
}

internal fun strings(value: JsonElement?): List<String> =
    value?.array()?.flatMap(::strings) ?: listOfNotNull(value?.primitive()?.content?.trim()?.takeIf(String::isNotEmpty))

private fun recipeSteps(value: JsonElement?): List<String> {
    value?.array()?.let { return it.flatMap(::recipeSteps) }
    val node = value?.obj()
    val raw = if (node == null) value?.primitive()?.content.orEmpty() else {
        if (node.containsKey("itemListElement")) return recipeSteps(node["itemListElement"])
        if (node.containsKey("item")) return recipeSteps(node["item"])
        node.text("text").ifBlank { node.text("name") }
    }
    return raw.replace(Regex("""(?i)<br\s*/?>|</(?:p|li)>"""), "\n")
        .lineSequence().map(::cleanHtml).filter(String::isNotBlank).toList()
}

private fun parseNutrition(node: JsonObject): Nutrition? {
    fun amount(key: String) = node[key]?.primitive()?.content?.let {
        Regex("""^\s*(\d+(?:[.,]\d+)?)""").find(it)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
            ?.takeIf(Double::isFinite)
    }
    val energy = amount("calories") ?: return null
    val kcal = if (node["calories"]?.primitive()?.content?.contains("kj", ignoreCase = true) == true) energy / 4.184
        else energy
    val protein = amount("proteinContent") ?: return null
    val carbs = amount("carbohydrateContent") ?: return null
    val fat = amount("fatContent") ?: return null
    return Nutrition(kcal, protein, carbs, fat)
}
