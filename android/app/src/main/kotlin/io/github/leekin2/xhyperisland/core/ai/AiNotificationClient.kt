package io.github.leekin2.xhyperisland.core.ai

import io.github.leekin2.xhyperisland.core.net.SmallHttp
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap

internal data class AiRequestConfig(
    val url: String,
    val apiKey: String,
    val model: String,
    val prompt: String = "",
    val customFields: String = AiNotificationClient.DEFAULT_CUSTOM_FIELDS,
    val timeoutSeconds: Int = 3,
    val promptInUser: Boolean = false,
    val temperature: Double = 0.1,
    val maxTokens: Int = 50,
)

internal data class AiSummary(
    val left: String,
    val right: String,
)

internal data class AiHttpResponse(
    val code: Int,
    val body: String,
)

internal enum class AiParseStatus {
    OK,
    THINKING,
    INVALID_JSON,
    EMPTY_JSON,
}

internal data class AiSummaryResult(
    val summary: AiSummary? = null,
    val httpCode: Int = HttpURLConnection.HTTP_OK,
    val errorSummary: String? = null,
    val parseStatus: AiParseStatus = AiParseStatus.OK,
)

internal typealias AiHttpTransport = (
    url: String,
    apiKey: String,
    timeoutSeconds: Int,
    body: String,
) -> AiHttpResponse

internal object AiNotificationClient {

    const val DEFAULT_CUSTOM_FIELDS = "{}"
    const val DEFAULT_MODEL = "gpt-4o-mini"

    /** Far above any answer; the longest list of models of a public server is below 1 MB. */
    const val MAX_REPLY_BYTES = 4 * 1024 * 1024

    const val DEFAULT_PROMPT =
        "Summarize this notification in the same language as the notification. " +
            "Set \"left\" to the sender or app source (at most 14 characters) and \"right\" to a concise summary (at most 24 characters)."

    private const val JSON_ONLY_INSTRUCTION =
        "Return only a single JSON object with no extra text or code fences:"
    private const val JSON_SCHEMA_EXAMPLE =
        """{"left":"sender","right":"summary"}"""

    private const val MAX_ADAPTIVE_RETRIES = 2
    private const val TOKEN_PARAM_LEGACY = "max_tokens"
    private const val TOKEN_PARAM_COMPLETION = "max_completion_tokens"
    private const val PARAM_TEMPERATURE = "temperature"

    private val maxCompletionPrefixes = listOf("o1", "o3", "o4", "gpt-5")
    private val reservedRequestFields = setOf(
        "model",
        "messages",
        TOKEN_PARAM_LEGACY,
        TOKEN_PARAM_COMPLETION,
    )

    private data class LearnedParams(
        val tokenParam: String?,
        val omittedFields: Set<String> = emptySet(),
    )

    private val learnedParams = ConcurrentHashMap<String, LearnedParams>()

    internal fun clearLearnedParams() {
        learnedParams.clear()
    }

    fun formatUserContent(packageName: String, title: String, subtitle: String): String = buildString {
        append("App package: ").append(packageName)
        append("\nTitle: ").append(title)
        if (subtitle.isNotEmpty()) {
            append("\nBody: ").append(subtitle)
        }
    }

    fun buildMessages(
        prompt: String,
        userContent: String,
        promptInUser: Boolean,
    ): JSONArray {
        val effectivePrompt = prompt.trim().ifEmpty { DEFAULT_PROMPT }
        val messages = JSONArray()
        if (promptInUser) {
            val combined = buildString {
                append(effectivePrompt)
                append("\n\n").append(JSON_ONLY_INSTRUCTION).append('\n')
                append(JSON_SCHEMA_EXAMPLE).append("\n\n")
                append(userContent)
            }
            messages.put(JSONObject().put("role", "user").put("content", combined))
        } else {
            val system = "$effectivePrompt\n$JSON_ONLY_INSTRUCTION\n$JSON_SCHEMA_EXAMPLE"
            messages.put(JSONObject().put("role", "system").put("content", system))
            messages.put(JSONObject().put("role", "user").put("content", userContent))
        }
        return messages
    }

    fun buildRequestBody(
        config: AiRequestConfig,
        messages: JSONArray,
        tokenParam: String? = defaultTokenParam(normalizeModel(effectiveModel(config.model))),
        omittedFields: Set<String> = emptySet(),
    ): JSONObject {
        val body = JSONObject()
            .put("model", effectiveModel(config.model))
            .put("messages", messages)
        if (tokenParam != null && tokenParam !in omittedFields) {
            body.put(tokenParam, config.maxTokens)
        }
        if (PARAM_TEMPERATURE !in omittedFields) {
            body.put(PARAM_TEMPERATURE, config.temperature)
        }
        val custom = parseCustomFields(config.customFields)
        custom.keys().forEach { key ->
            if (key !in reservedRequestFields && key !in omittedFields) {
                body.put(key, custom.get(key))
            }
        }
        return body
    }

    fun summarize(
        config: AiRequestConfig,
        packageName: String,
        title: String,
        subtitle: String,
        checkThinking: Boolean = false,
        transport: AiHttpTransport = ::defaultPost,
    ): AiSummaryResult {
        val userContent = formatUserContent(packageName, title, subtitle)
        val messages = buildMessages(config.prompt, userContent, config.promptInUser)
        val response = postWithAdaptiveRetry(config, messages, transport)
        if (response.code != HttpURLConnection.HTTP_OK) {
            return AiSummaryResult(
                summary = null,
                httpCode = response.code,
                errorSummary = formatHttpError(response.code, response.body),
            )
        }
        return parseResponse(
            responseBody = response.body,
            fallbackLeft = title,
            fallbackRight = subtitle.ifEmpty { title },
            checkThinking = checkThinking,
        )
    }

    fun testConnection(
        config: AiRequestConfig,
        sampleUserContent: String,
        transport: AiHttpTransport = ::defaultPost,
    ): AiHttpResponse {
        val messages = JSONArray().put(
            JSONObject().put("role", "user").put("content", sampleUserContent),
        )
        return postWithAdaptiveRetry(config, messages, transport)
    }

    fun postWithAdaptiveRetry(
        config: AiRequestConfig,
        messages: JSONArray,
        transport: AiHttpTransport = ::defaultPost,
    ): AiHttpResponse {
        val url = config.url.trim()
        val apiKey = config.apiKey.trim()
        val normalizedModel = normalizeModel(effectiveModel(config.model))
        val cacheKey = "$url\u0000$normalizedModel"
        val learned = learnedParams[cacheKey]

        var tokenParam: String? = if (learned != null) learned.tokenParam else defaultTokenParam(normalizedModel)
        val omitted = learned?.omittedFields.orEmpty().toMutableSet()
        val triedTokenParams = mutableSetOf<String>()
        tokenParam?.let(triedTokenParams::add)
        val customKeys = parseCustomFields(config.customFields).let { obj ->
            buildList {
                obj.keys().forEach { key ->
                    if (key !in reservedRequestFields) add(key)
                }
            }
        }

        var adapted = false
        var response = AiHttpResponse(0, "")
        for (attempt in 0..MAX_ADAPTIVE_RETRIES) {
            val payload = buildRequestBody(config, messages, tokenParam, omitted)
            response = transport(url, apiKey, config.timeoutSeconds, payload.toString())
            if (response.code == HttpURLConnection.HTTP_OK) {
                if (adapted) {
                    learnedParams[cacheKey] = LearnedParams(tokenParam, omitted.toSet())
                }
                return response
            }
            if (attempt == MAX_ADAPTIVE_RETRIES || !isAdaptableStatus(response.code)) {
                return response
            }
            val sentFields = buildList {
                if (tokenParam != null && tokenParam !in omitted) add(tokenParam)
                if (PARAM_TEMPERATURE !in omitted) add(PARAM_TEMPERATURE)
                customKeys.forEach { key ->
                    if (key !in omitted) add(key)
                }
            }
            val rejected = detectRejectedField(response.body, sentFields) ?: return response
            if (rejected == TOKEN_PARAM_LEGACY || rejected == TOKEN_PARAM_COMPLETION) {
                val alternate = if (rejected == TOKEN_PARAM_LEGACY) {
                    TOKEN_PARAM_COMPLETION
                } else {
                    TOKEN_PARAM_LEGACY
                }
                if (alternate !in triedTokenParams && alternate !in omitted) {
                    tokenParam = alternate
                    triedTokenParams.add(alternate)
                } else {
                    omitted.add(rejected)
                    tokenParam = null
                }
            } else {
                omitted.add(rejected)
            }
            adapted = true
        }
        return response
    }

    fun parseResponse(
        responseBody: String,
        fallbackLeft: String,
        fallbackRight: String,
        checkThinking: Boolean = false,
    ): AiSummaryResult {
        val root = runCatching { JSONObject(responseBody) }.getOrNull()
            ?: return AiSummaryResult(summary = null, parseStatus = AiParseStatus.INVALID_JSON)
        if (checkThinking && isThinkingResponse(root)) {
            return AiSummaryResult(summary = null, parseStatus = AiParseStatus.THINKING)
        }
        val content = root.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            ?.trim()
            .orEmpty()
        if (content.isEmpty()) {
            return AiSummaryResult(summary = null, parseStatus = AiParseStatus.INVALID_JSON)
        }
        val jsonSlice = extractFirstJsonObject(content)
            ?: return AiSummaryResult(summary = null, parseStatus = AiParseStatus.INVALID_JSON)
        val parsed = runCatching { JSONObject(jsonSlice) }.getOrNull()
            ?: return AiSummaryResult(summary = null, parseStatus = AiParseStatus.INVALID_JSON)
        val left = parsed.optString("left", "").trim()
        val right = parsed.optString("right", "").trim()
        if (left.isEmpty() && right.isEmpty()) {
            return AiSummaryResult(summary = null, parseStatus = AiParseStatus.EMPTY_JSON)
        }
        val resolvedLeft = left.ifEmpty { fallbackLeft.ifEmpty { right } }
        val resolvedRight = right.ifEmpty { fallbackRight.ifEmpty { left } }
        return AiSummaryResult(
            summary = AiSummary(left = resolvedLeft, right = resolvedRight),
            parseStatus = AiParseStatus.OK,
        )
    }

    /** Formats HTTP failure metadata without logging raw response bodies that may echo notification text. */
    fun formatHttpError(code: Int, body: String): String {
        val error = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
        val parts = buildList {
            error?.optString("code")?.trim()?.takeIf(String::isNotEmpty)?.let { add("code=$it") }
            error?.optString("type")?.trim()?.takeIf(String::isNotEmpty)?.let { add("type=$it") }
            error?.optString("param")?.trim()?.takeIf(String::isNotEmpty)?.let { add("param=$it") }
        }
        return if (parts.isEmpty()) "HTTP $code" else "HTTP $code (${parts.joinToString(", ")})"
    }

    internal fun extractFirstJsonObject(raw: String): String? {
        var start = -1
        var depth = 0
        var inString = false
        var escaped = false
        for (index in raw.indices) {
            val ch = raw[index]
            if (start < 0) {
                if (ch == '{') {
                    start = index
                    depth = 1
                }
                continue
            }
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return raw.substring(start, index + 1)
                    }
                }
            }
        }
        return null
    }

    internal fun isThinkingResponse(root: JSONObject): Boolean {
        val choice = root.optJSONArray("choices")?.optJSONObject(0)
        val message = choice?.optJSONObject("message")
        val logprobs = choice?.optJSONObject("logprobs")
        val usage = root.optJSONObject("usage")
        val completion = usage?.optJSONObject("completion_tokens_details")
        val output = usage?.optJSONObject("output_tokens_details")
        return listOf(
            message?.opt("reasoning_content"),
            message?.opt("reasoning"),
            message?.opt("reasoning_details"),
            message?.opt("thinking"),
            choice?.opt("reasoning_content"),
            choice?.opt("reasoning"),
            logprobs?.opt("reasoning_content"),
            completion?.opt("reasoning_tokens"),
            output?.opt("reasoning_tokens"),
        ).any(::hasThinkingValue)
    }

    private fun hasThinkingValue(value: Any?): Boolean = when (value) {
        null, JSONObject.NULL, false -> false
        is String -> value.isNotBlank()
        is Number -> value.toDouble() > 0.0
        is JSONArray -> value.length() > 0
        is JSONObject -> value.length() > 0
        else -> true
    }

    private fun isAdaptableStatus(code: Int): Boolean =
        code == HttpURLConnection.HTTP_BAD_REQUEST || code == 422

    private fun detectRejectedField(body: String, sentFields: List<String>): String? {
        if (sentFields.isEmpty()) return null
        val root = runCatching { JSONObject(body) }.getOrNull()
        val error = root?.optJSONObject("error")
        val errorParam = error?.optString("param").orEmpty().trim()
        val errorCode = error?.optString("code").orEmpty().lowercase()
        val message = buildString {
            error?.optString("message")?.let(::append)
            val detail = root?.opt("detail")
            if (detail != null && detail != JSONObject.NULL) {
                if (isNotEmpty()) append(' ')
                append(detail.toString())
            }
            if (isEmpty()) append(body)
        }.lowercase()

        if (errorParam.isNotEmpty()) {
            sentFields.firstOrNull { it.equals(errorParam, ignoreCase = true) }?.let { return it }
        }
        val hintsFieldIssue = hasRejectionWording(message) ||
            errorCode.contains("unsupported") ||
            errorCode.contains("unknown") ||
            errorCode.contains("invalid")
        if (!hintsFieldIssue) return null
        return sentFields.firstOrNull { field -> containsFieldToken(message, field.lowercase()) }
    }

    private fun containsFieldToken(text: String, field: String): Boolean {
        var index = text.indexOf(field)
        while (index >= 0) {
            val beforeOk = index == 0 || !isIdentifierChar(text[index - 1])
            val after = index + field.length
            val afterOk = after == text.length || !isIdentifierChar(text[after])
            if (beforeOk && afterOk) return true
            index = text.indexOf(field, index + 1)
        }
        return false
    }

    private fun isIdentifierChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

    private fun hasRejectionWording(message: String): Boolean = listOf(
        "unsupported",
        "not supported",
        "unknown parameter",
        "unknown field",
        "unknown name",
        "unrecognized",
        "not allowed",
        "not permitted",
        "extra inputs",
        "invalid parameter",
        "use max_",
        "does not support",
    ).any(message::contains)

    private fun parseCustomFields(raw: String): JSONObject {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == DEFAULT_CUSTOM_FIELDS) return JSONObject()
        return runCatching { JSONObject(trimmed) }.getOrDefault(JSONObject())
    }

    private fun defaultTokenParam(normalizedModel: String): String =
        if (maxCompletionPrefixes.any(normalizedModel::startsWith)) {
            TOKEN_PARAM_COMPLETION
        } else {
            TOKEN_PARAM_LEGACY
        }

    private fun effectiveModel(model: String): String = model.trim().ifEmpty { DEFAULT_MODEL }

    private fun normalizeModel(model: String): String =
        model.trim().lowercase().substringAfterLast('/')

    private fun defaultPost(
        url: String,
        apiKey: String,
        timeoutSeconds: Int,
        body: String,
    ): AiHttpResponse {
        val reply = SmallHttp.request(
            url = url,
            headers = jsonHeaders(apiKey) + ("Content-Type" to "application/json"),
            body = body.toByteArray(),
            timeoutMs = timeoutSeconds.coerceAtLeast(1) * 1_000,
            maxBytes = MAX_REPLY_BYTES,
        )
        return AiHttpResponse(reply.code, reply.text())
    }

    fun jsonHeaders(apiKey: String): Map<String, String> = buildMap {
        put("Accept", "application/json")
        if (apiKey.isNotEmpty()) put("Authorization", "Bearer $apiKey")
    }
}
