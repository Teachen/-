package com.twentyminutes.supervisor.suggestions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class OpenAiCompatibleProvider(
    private val client: OkHttpClient = defaultClient(),
) : SuggestionProvider {
    override suspend fun generate(
        request: SuggestionRequest,
        config: ProviderConfig,
    ): SuggestionSet {
        val endpoint = endpointFor(config.baseUrl)
            ?: throw ProviderException("服务地址必须是有效的 HTTPS 地址")
        require(config.model.isNotBlank()) { "模型名不能为空" }
        require(config.apiKey.isNotBlank()) { "API Key 不能为空" }

        val payload = buildPayload(request, config.model)
        val httpRequest = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val body = withContext(Dispatchers.IO) { execute(httpRequest) }
        return parseSuggestion(body)
    }

    private fun buildPayload(request: SuggestionRequest, model: String): JSONObject {
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(request.nowEpochMillis).atZone(zone)
        val context = JSONObject()
            .put("app_name", request.appLabel)
            .put("app_category", request.appCategory ?: "未声明")
            .put("local_time", now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
            .put("weekday", now.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.CHINA))
            .put("continuous_minutes", request.activeMinutes)
            .put("reminder_interval_minutes", request.thresholdMinutes)
            .put("active_goals", JSONArray(request.goals))

        request.previous?.let { previous ->
            context.put(
                "previous_suggestions",
                JSONArray().put(previous.insight).put(
                    JSONArray(previous.actions.map { "${it.title}：${it.detail}" }),
                ),
            )
        }

        val systemPrompt = """
            你是一个克制、不说教的中文行为设计教练。用户刚刚连续使用某个应用达到提醒间隔。
            请用“一个长期主义者/高手会如何分配这一刻”的视角，生成一条点拨和两个具体时间安排。
            要求：
            1. 只输出 JSON，不要 Markdown。结构必须是：
               {"insight":"一句话点拨","actions":[{"title":"标题","detail":"具体怎么做及能得到什么","durationMinutes":15},{"title":"标题2","detail":"具体怎么做及能得到什么","durationMinutes":30}]}
            2. insight 不超过 70 个汉字，actions 必须恰好两个；标题不超过 18 个汉字，detail 不超过 90 个汉字。
            3. 两个安排必须有差异，可直接执行，单个时长 1–60 分钟；可以是短行动，也可以是 30–60 分钟的完整安排。
            4. 结合当前时间、应用情境和用户目标，但不要把目标当成事实臆测。
            5. 不羞辱用户，不编造任何真实人物的原话或故事，不做医疗、财务或收益保证。
            6. 如果提供了 previous_suggestions，新内容必须换一个角度并有不同的行动。
        """.trimIndent()

        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", context.toString()))

        return JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", 0.8)
    }

    private suspend fun execute(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(ProviderException("模型服务连接失败"))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        val body = it.body?.string().orEmpty()
                        if (!it.isSuccessful) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    ProviderException("模型服务返回 HTTP ${it.code}"),
                                )
                            }
                            return
                        }
                        if (continuation.isActive) continuation.resume(body)
                    }
                }
            },
        )
    }

    internal fun parseSuggestion(responseBody: String): SuggestionSet {
        val content = runCatching {
            JSONObject(responseBody)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        }.getOrElse { throw ProviderException("模型响应缺少内容") }

        val json = extractJsonObject(content)
            ?: throw ProviderException("模型没有返回合法 JSON")
        val parsed = runCatching { JSONObject(json) }
            .getOrElse { throw ProviderException("模型 JSON 无法解析") }

        val insight = parsed.optString("insight").trim()
        val actionsJson = parsed.optJSONArray("actions")
            ?: parsed.optJSONArray("suggestions")
            ?: throw ProviderException("模型结果缺少两个安排")
        if (insight.isBlank() || actionsJson.length() != 2) {
            throw ProviderException("模型结果结构不完整")
        }

        val actions = buildList {
            for (index in 0 until actionsJson.length()) {
                val action = actionsJson.optJSONObject(index)
                    ?: throw ProviderException("模型安排格式错误")
                val title = action.optString("title").trim()
                val detail = action.optString("detail").trim()
                val duration = action.optInt("durationMinutes", -1)
                if (title.isBlank() || detail.isBlank() || duration !in 1..60) {
                    throw ProviderException("模型安排内容不完整")
                }
                add(
                    ActionSuggestion(
                        title = title.take(40),
                        detail = detail.take(240),
                        durationMinutes = duration,
                    ),
                )
            }
        }
        if (actions[0] == actions[1]) throw ProviderException("模型给出了重复安排")

        return SuggestionSet(
            insight = insight.take(140),
            actions = actions,
            source = SuggestionSource.AI,
        )
    }

    private fun extractJsonObject(content: String): String? {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        return if (start >= 0 && end > start) content.substring(start, end + 1) else null
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            // Reminder generation applies its own 8-second deadline. A connection
            // test may deliberately use the full 20 seconds for a cold model.
            .callTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        fun endpointFor(baseUrl: String): String? {
            val normalized = baseUrl.trim().trimEnd('/')
            val candidate = if (normalized.endsWith("/chat/completions")) {
                normalized
            } else {
                "$normalized/chat/completions"
            }
            val parsed = candidate.toHttpUrlOrNull() ?: return null
            if (!parsed.isHttps) return null
            return parsed.toString()
        }
    }
}
