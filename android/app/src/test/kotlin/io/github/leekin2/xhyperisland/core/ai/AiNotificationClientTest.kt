package io.github.leekin2.xhyperisland.core.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AiNotificationClientTest {

    @Before
    fun setUp() {
        AiNotificationClient.clearLearnedParams()
    }

    @Test
    fun requestBodyUsesEnglishPromptAndEmptyDefaultCustomFields() {
        val config = AiRequestConfig(
            url = "https://api.example.com/v1/chat/completions",
            apiKey = "secret",
            model = "gpt-4o-mini",
            prompt = "",
            timeoutSeconds = 5,
            promptInUser = false,
            temperature = 0.2,
            maxTokens = 60,
        )
        assertEquals("{}", config.customFields)

        val userContent = AiNotificationClient.formatUserContent(
            packageName = "org.telegram.messenger",
            title = "Alex",
            subtitle = "Dinner is ready at 7pm",
        )
        val messages = AiNotificationClient.buildMessages(config.prompt, userContent, config.promptInUser)
        val body = AiNotificationClient.buildRequestBody(config, messages)

        assertEquals("gpt-4o-mini", body.getString("model"))
        assertEquals(60, body.getInt("max_tokens"))
        assertEquals(0.2, body.getDouble("temperature"), 0.0001)
        assertFalse(body.has("enable_thinking"))
        assertEquals(2, body.getJSONArray("messages").length())
        val systemText = body.getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(systemText.contains("same language"))
        assertTrue(systemText.contains("14"))
        assertTrue(systemText.contains("24"))
        assertTrue(systemText.contains("JSON"))
    }

    @Test
    fun customPromptOverridesDefaultPrompt() {
        val messages = AiNotificationClient.buildMessages(
            prompt = "Keep it super brief.",
            userContent = "Title: Test",
            promptInUser = true,
        )
        assertEquals(1, messages.length())
        val content = messages.getJSONObject(0).getString("content")
        assertTrue(content.startsWith("Keep it super brief."))
        assertFalse(content.contains(AiNotificationClient.DEFAULT_PROMPT))
    }

    @Test
    fun switchesMaxTokensToMaxCompletionTokensAndCachesPerEndpointAndModel() {
        val sentBodies = mutableListOf<JSONObject>()
        val config = AiRequestConfig(
            url = "https://api.example.com/v1/chat/completions",
            apiKey = "k",
            model = "custom-model",
        )
        val transport: AiHttpTransport = { _, _, _, body ->
            val json = JSONObject(body)
            sentBodies.add(json)
            if (json.has("max_tokens")) {
                AiHttpResponse(
                    400,
                    """{"error":{"message":"Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead.","param":"max_tokens","code":"unsupported_parameter"}}""",
                )
            } else {
                AiHttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"{\"left\":\"Alex\",\"right\":\"Dinner at 7\"}"}}]}""",
                )
            }
        }

        val first = AiNotificationClient.summarize(config, "pkg", "Alex", "Dinner at 7", transport = transport)
        assertNotNull(first.summary)
        assertEquals(2, sentBodies.size)
        assertTrue(sentBodies[0].has("max_tokens"))
        assertTrue(sentBodies[1].has("max_completion_tokens"))
        assertFalse(sentBodies[1].has("max_tokens"))

        // Second call should reuse learned max_completion_tokens without retrying.
        val second = AiNotificationClient.summarize(config, "pkg", "Alex", "On my way", transport = transport)
        assertNotNull(second.summary)
        assertEquals(3, sentBodies.size)
        assertTrue(sentBodies[2].has("max_completion_tokens"))
        assertFalse(sentBodies[2].has("max_tokens"))
    }

    @Test
    fun switchesMaxCompletionTokensToMaxTokensWhenRejected() {
        val sentBodies = mutableListOf<JSONObject>()
        val config = AiRequestConfig(
            url = "https://api.example.com/v1/chat/completions",
            apiKey = "k",
            model = "o3-mini",
        )
        val transport: AiHttpTransport = { _, _, _, body ->
            val json = JSONObject(body)
            sentBodies.add(json)
            if (json.has("max_completion_tokens")) {
                AiHttpResponse(
                    422,
                    """{"error":{"message":"Unknown parameter: max_completion_tokens","param":"max_completion_tokens"}}""",
                )
            } else {
                AiHttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"{\"left\":\"Bank\",\"right\":\"Payment done\"}"}}]}""",
                )
            }
        }

        val result = AiNotificationClient.summarize(config, "pkg", "Bank", "Payment done", transport = transport)
        assertNotNull(result.summary)
        assertEquals(2, sentBodies.size)
        assertTrue(sentBodies[0].has("max_completion_tokens"))
        assertTrue(sentBodies[1].has("max_tokens"))
    }

    @Test
    fun removesRejectedTemperatureAndCustomFieldAcrossTwoRetries() {
        val sentBodies = mutableListOf<JSONObject>()
        val config = AiRequestConfig(
            url = "https://api.example.com/v1/chat/completions",
            apiKey = "k",
            model = "reasoning-x",
            customFields = """{"enable_thinking":false}""",
        )
        val transport: AiHttpTransport = { _, _, _, body ->
            val json = JSONObject(body)
            sentBodies.add(json)
            when {
                json.has("enable_thinking") -> AiHttpResponse(
                    400,
                    """{"error":{"message":"Unknown name \"enable_thinking\": Cannot find field.","type":"invalid_request_error"}}""",
                )
                json.has("temperature") -> AiHttpResponse(
                    422,
                    """{"error":{"message":"Unsupported value: 'temperature' does not support 0.1 with this model.","param":"temperature"}}""",
                )
                else -> AiHttpResponse(
                    200,
                    """{"choices":[{"message":{"content":"{\"left\":\"Mom\",\"right\":\"Call me\"}"}}]}""",
                )
            }
        }

        val result = AiNotificationClient.summarize(config, "pkg", "Mom", "Please call me", transport = transport)
        assertEquals(AiSummary("Mom", "Call me"), result.summary)
        assertEquals(3, sentBodies.size)
        assertTrue(sentBodies[0].has("enable_thinking"))
        assertTrue(sentBodies[0].has("temperature"))
        assertFalse(sentBodies[1].has("enable_thinking"))
        assertTrue(sentBodies[1].has("temperature"))
        assertFalse(sentBodies[2].has("enable_thinking"))
        assertFalse(sentBodies[2].has("temperature"))
    }

    @Test
    fun parsesFencedAndProseWrappedJson() {
        val fenced = """{"choices":[{"message":{"content":"```json\n{\"left\":\"Courier\",\"right\":\"Parcel in locker\"}\n```"}}]}"""
        val fencedResult = AiNotificationClient.parseResponse(fenced, "Title", "Body")
        assertEquals(AiSummary("Courier", "Parcel in locker"), fencedResult.summary)

        val wrapped = """{"choices":[{"message":{"content":"Sure! Here is the result: {\"left\":\"Alex\",\"right\":\"See you at 8 {sharp}\"} Hope that helps."}}]}"""
        val wrappedResult = AiNotificationClient.parseResponse(wrapped, "Title", "Body")
        assertEquals(AiSummary("Alex", "See you at 8 {sharp}"), wrappedResult.summary)
    }

    @Test
    fun fillsMissingSideFromNotificationFallback() {
        val onlyLeft = """{"choices":[{"message":{"content":"{\"left\":\"Alex\",\"right\":\"\"}"}}]}"""
        val leftResult = AiNotificationClient.parseResponse(onlyLeft, "Original Title", "Original Body")
        assertEquals(AiSummary("Alex", "Original Body"), leftResult.summary)

        val onlyRight = """{"choices":[{"message":{"content":"{\"left\":\"\",\"right\":\"Short summary\"}"}}]}"""
        val rightResult = AiNotificationClient.parseResponse(onlyRight, "Original Title", "Original Body")
        assertEquals(AiSummary("Original Title", "Short summary"), rightResult.summary)
    }

    @Test
    fun returnsNullOnMalformedOrEmptyResponse() {
        val malformed = """{"choices":[{"message":{"content":"not json at all"}}]}"""
        assertNull(AiNotificationClient.parseResponse(malformed, "T", "B").summary)

        val brokenJson = """{"choices":[{"message":{"content":"{\"left\":\"unterminated"}}]}"""
        assertNull(AiNotificationClient.parseResponse(brokenJson, "T", "B").summary)

        val emptyBoth = """{"choices":[{"message":{"content":"{\"left\":\"\",\"right\":\"\"}"}}]}"""
        val emptyResult = AiNotificationClient.parseResponse(emptyBoth, "T", "B")
        assertNull(emptyResult.summary)
        assertEquals(AiParseStatus.EMPTY_JSON, emptyResult.parseStatus)

        assertNull(AiNotificationClient.parseResponse("not-a-json", "T", "B").summary)
    }

    @Test
    fun errorSummaryLogsOnlyMetadataNeverBody() {
        val body = """{"error":{"message":"Sensitive notification text leaked here","code":"invalid_api_key","type":"authentication_error","param":"temperature"}}"""
        val summary = AiNotificationClient.formatHttpError(401, body)
        assertEquals("HTTP 401 (code=invalid_api_key, type=authentication_error, param=temperature)", summary)
        assertFalse(summary.contains("Sensitive"))
    }
}
