package io.github.leekin2.xhyperisland.compose.service

import io.github.leekin2.xhyperisland.compose.data.AiConfigSettings
import io.github.leekin2.xhyperisland.core.ai.AiNotificationClient
import io.github.leekin2.xhyperisland.core.ai.AiParseStatus
import io.github.leekin2.xhyperisland.core.ai.AiRequestConfig
import io.github.leekin2.xhyperisland.core.net.SmallHttp
import org.json.JSONObject
import java.net.HttpURLConnection

internal object AiConfigService {

    fun fetchModels(
        chatUrl: String,
        apiKey: String,
        unexpectedFormatMessage: String,
    ): List<String> {
        val reply = SmallHttp.request(
            url = deriveModelsUrl(chatUrl),
            headers = AiNotificationClient.jsonHeaders(apiKey.trim()),
            timeoutMs = 15_000,
            maxBytes = AiNotificationClient.MAX_REPLY_BYTES,
        )
        if (reply.code != HttpURLConnection.HTTP_OK) {
            throw IllegalStateException(AiNotificationClient.formatHttpError(reply.code, reply.text()))
        }
        val data = JSONObject(reply.text()).optJSONArray("data")
            ?: throw IllegalStateException(unexpectedFormatMessage)
        return buildList {
            for (index in 0 until data.length()) {
                data.optJSONObject(index)?.optString("id")?.takeIf(String::isNotEmpty)?.let(::add)
            }
        }.distinct().sorted()
    }

    fun testConnection(settings: AiConfigSettings, sampleUserContent: String): String {
        require(settings.url.isNotBlank())
        val response = AiNotificationClient.testConnection(
            config = settings.toRequestConfig(),
            sampleUserContent = sampleUserContent,
        )
        if (response.code != HttpURLConnection.HTTP_OK) {
            throw IllegalStateException(AiNotificationClient.formatHttpError(response.code, response.body))
        }
        val message = JSONObject(response.body)
            .optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
        return message?.optString("content").orEmpty().trim()
    }

    fun requestNotificationText(
        settings: AiConfigSettings,
        sampleTitle: String,
        sampleBody: String,
        thinkingError: String,
        invalidJsonError: String,
        emptyJsonError: String,
    ): Pair<String, String> {
        require(settings.url.isNotBlank())
        val result = AiNotificationClient.summarize(
            config = settings.toRequestConfig(),
            packageName = "com.example.app",
            title = sampleTitle,
            subtitle = sampleBody,
            checkThinking = true,
        )
        if (result.errorSummary != null) {
            throw IllegalStateException(result.errorSummary)
        }
        return when (result.parseStatus) {
            AiParseStatus.THINKING -> throw IllegalStateException(thinkingError)
            AiParseStatus.INVALID_JSON -> throw IllegalStateException(invalidJsonError)
            AiParseStatus.EMPTY_JSON -> throw IllegalStateException(emptyJsonError)
            AiParseStatus.OK -> {
                val summary = result.summary ?: throw IllegalStateException(emptyJsonError)
                summary.left to summary.right
            }
        }
    }

    private fun AiConfigSettings.toRequestConfig(): AiRequestConfig = AiRequestConfig(
        url = url,
        apiKey = apiKey,
        model = model,
        prompt = prompt,
        customFields = customFields,
        timeoutSeconds = timeout,
        promptInUser = promptInUser,
        temperature = temperature,
        maxTokens = maxTokens,
    )

    private fun deriveModelsUrl(chatUrl: String): String {
        val url = chatUrl.trim().trimEnd('/')
        val lower = url.lowercase()
        val chatIndex = lower.lastIndexOf("/chat/completions")
        if (chatIndex >= 0) return url.substring(0, chatIndex) + "/models"
        val versionIndex = lower.indexOf("/v1/")
        if (versionIndex >= 0) return url.substring(0, versionIndex + 3) + "/models"
        return "$url/models"
    }
}
