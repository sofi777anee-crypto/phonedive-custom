package app.phonedive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.coroutineContext

/** A model exposed by any OpenAI-compatible endpoint. */
data class CustomModelInfo(val id: String, val name: String = id) {
    fun toJson() = JSONObject().put("id", id).put("name", name)

    companion object {
        fun fromJson(value: JSONObject): CustomModelInfo? {
            val id = value.optString("id").trim()
            return id.takeIf { it.isNotEmpty() }?.let { CustomModelInfo(it, value.optString("name").ifBlank { it }) }
        }

        fun listFromJson(raw: String): List<CustomModelInfo> = runCatching {
            val array = JSONArray(raw)
            buildList { for (i in 0 until array.length()) fromJson(array.optJSONObject(i) ?: JSONObject())?.let(::add) }
        }.getOrDefault(emptyList())

        fun listToJson(models: List<CustomModelInfo>) = JSONArray().apply { models.forEach { put(it.toJson()) } }.toString()
    }
}

object CustomProviderCatalog {
    fun apiRoot(raw: String): String {
        var value = raw.trim().removeSuffix("/")
        if (value.endsWith("/chat/completions")) value = value.removeSuffix("/chat/completions")
        if (value.endsWith("/models")) value = value.removeSuffix("/models")
        return value
    }

    suspend fun fetchModels(baseUrl: String, apiKey: String): List<CustomModelInfo> = withContext(Dispatchers.IO) {
        val root = apiRoot(baseUrl)
        require(root.startsWith("http://") || root.startsWith("https://")) { "Base URL must start with http:// or https://" }
        val request = Request.Builder().url("$root/models").header("Accept", "application/json")
            .header("Authorization", "Bearer ${apiKey.trim()}").get().build()
        Http.cloud.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw PlannerError("Custom models HTTP ${response.code}")
            parseModels(response.body?.string().orEmpty())
        }
    }

    fun parseModels(raw: String): List<CustomModelInfo> = runCatching {
        val root = JSONObject(raw)
        val array = root.optJSONArray("data") ?: root.optJSONArray("models") ?: JSONArray()
        buildList { for (i in 0 until array.length()) fromAny(array.opt(i))?.let(::add) }
    }.getOrElse {
        runCatching {
            val array = JSONArray(raw)
            buildList { for (i in 0 until array.length()) fromAny(array.opt(i))?.let(::add) }
        }.getOrDefault(emptyList())
    }

    private fun fromAny(value: Any?): CustomModelInfo? = when (value) {
        is JSONObject -> CustomModelInfo.fromJson(value)
        is String -> value.trim().takeIf { it.isNotEmpty() }?.let { CustomModelInfo(it) }
        else -> null
    }
}

/** Generic OpenAI-compatible chat-completions planner for local, hosted, or third-party models. */
class CustomPlanner(private val baseUrl: String, private val apiKey: String, private val model: String) : Planner {
    override val name = "custom:$model"
    private val media = "application/json; charset=utf-8".toMediaType()

    override suspend fun stream(turn: Turn, onText: (String) -> Unit) = withContext(Dispatchers.IO) {
        val content: Any = if (turn.image == null) turn.text else JSONArray()
            .put(JSONObject().put("type", "text").put("text", turn.text))
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${turn.image}")))
        val body = JSONObject().put("model", model).put("stream", true).put("temperature", 0.15)
            .put("max_tokens", if (turn.thinking) 1400 else 800)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", turn.system))
                .put(JSONObject().put("role", "user").put("content", content))).toString()
        val request = Request.Builder().url(CustomProviderCatalog.apiRoot(baseUrl) + "/chat/completions")
            .header("Authorization", "Bearer ${apiKey.trim()}").header("Accept", "text/event-stream")
            .post(body.toRequestBody(media)).build()
        Http.cloud.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw PlannerError("Custom HTTP ${response.code} ${response.body?.string()?.take(300).orEmpty()}".trim())
            val reader = response.body?.charStream()?.buffered() ?: return@use
            while (true) {
                coroutineContext.ensureActive()
                val line = reader.readLine() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.substringAfter(':').trim()
                if (data == "[DONE]") break
                extractChatDeltaContent(data)?.takeIf { it.isNotEmpty() }?.let(onText)
            }
        }
    }
}
