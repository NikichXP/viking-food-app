package com.nikichxp.food.ai

import com.fasterxml.jackson.databind.JsonNode
import com.nikichxp.food.config.AppProperties
import kotlinx.coroutines.reactor.awaitSingle
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import java.util.Base64

class GeneratedImage(val bytes: ByteArray, val mime: String)

@Component
class OpenRouterClient(private val props: AppProperties, builder: WebClient.Builder) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val cfg = props.openRouter
    private val http = builder.baseUrl(cfg.baseUrl.trimEnd('/'))
        .defaultHeader("Authorization", "Bearer ${cfg.apiKey}")
        .defaultHeader("HTTP-Referer", "https://github.com/NikichXP")
        .defaultHeader("X-Title", "Viking Food Picker")
        .build()

    val enabled get() = cfg.apiKey.isNotBlank()

    suspend fun chat(body: Map<String, Any?>): JsonNode {
        val messages = (body["messages"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        log.info("OpenRouter → {}\n{}", body["model"], messages.joinToString("\n") { "[${it["role"]}] ${it["content"]}" })
        return post("/chat/completions", body).path("choices").path(0).path("message")
    }

    suspend fun generateImage(model: AIModel, prompt: String): GeneratedImage = when (model.api) {
        AIApi.CHAT -> {
            val message = chat(mapOf(
                "model" to model.id,
                "modalities" to listOf("image", "text"),
                "messages" to listOf(mapOf("role" to "user", "content" to prompt)),
            ))
            val url = message.path("images").path(0).path("image_url").path("url").asText()
            require(url.startsWith("data:")) { "no image in response: ${message.toString().take(200)}" }
            GeneratedImage(Base64.getDecoder().decode(url.substringAfter("base64,")), url.substringAfter("data:").substringBefore(';'))
        }
        AIApi.IMAGES -> {
            log.info("OpenRouter → {} (images)\n{}", model.id, prompt)
            val data = post("/images/generations", mapOf("model" to model.id, "prompt" to prompt)).path("data").path(0)
            require(data.has("b64_json")) { "no image in response: ${data.toString().take(200)}" }
            GeneratedImage(Base64.getDecoder().decode(data.path("b64_json").asText()), data.path("media_type").asText("image/png"))
        }
    }

    private suspend fun post(path: String, body: Map<String, Any?>): JsonNode {
        check(enabled) { "OPENROUTER_API_KEY is not configured" }
        val (status, json) = http.post().uri(path).contentType(MediaType.APPLICATION_JSON).bodyValue(body + ("usage" to mapOf("include" to true)))
            .exchangeToMono { r -> r.bodyToMono(JsonNode::class.java).map { r.statusCode() to it } }
            .awaitSingle()
        if (!status.is2xxSuccessful || json.has("error")) error("OpenRouter ${status.value()}: ${json.path("error").path("message").asText(json.toString().take(300))}")
        val usage = json.path("usage")
        log.info("OpenRouter ← {} tokens in {} out {} cost \${}", body["model"],
            usage.path("prompt_tokens").asText("?"), usage.path("completion_tokens").asText("?"), usage.path("cost").asText("?"))
        return json
    }
}
