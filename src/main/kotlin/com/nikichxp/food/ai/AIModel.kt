package com.nikichxp.food.ai

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.repository.kotlin.CoroutineCrudRepository
import com.nikichxp.food.user.User
import org.springframework.stereotype.Service

enum class AIPurpose { IMAGE, RANKING }

/** Which OpenRouter endpoint the model is called through: image-only models reject chat/completions. */
enum class AIApi { CHAT, IMAGES }

/** An OpenRouter model; [id] is its OpenRouter id. Edit the `ai_models` collection to add models or move defaults. */
@Document("ai_models")
data class AIModel(
    @Id val id: String,
    val purposes: Set<AIPurpose>,
    val api: AIApi = AIApi.CHAT,
    val defaultFor: Set<AIPurpose> = emptySet(),
    val enabled: Boolean = true,
    /** Shown in the settings dropdown next to the id, e.g. the measured price. */
    val note: String? = null,
) {
    /** URL- and object-key-safe name, e.g. google-gemini-nano-banana-3. */
    val slug get() = id.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
}

interface AIModelRepository : CoroutineCrudRepository<AIModel, String>

@Service
class AIModelService(private val repo: AIModelRepository) {
    private val log = LoggerFactory.getLogger(javaClass)

    @EventListener(ApplicationReadyEvent::class)
    fun seed() = runBlocking {
        // Only adds missing models, so edits made in Mongo (defaults, enabled, notes) survive restarts
        val known = repo.findAll().toList().map { it.id }.toSet()
        val missing = SEED.filter { it.id !in known }
        if (missing.isNotEmpty()) {
            repo.saveAll(missing).toList()
            log.info("Seeded ai_models with {}", missing.map { it.id })
        }
    }

    suspend fun default(purpose: AIPurpose): AIModel = enabled().firstOrNull { purpose in it.defaultFor }
        ?: error("No enabled default model for $purpose in ai_models")

    /** The user's own choice if it is still enabled for [purpose], otherwise the default. */
    suspend fun forUser(user: User, purpose: AIPurpose): AIModel {
        val chosen = when (purpose) { AIPurpose.IMAGE -> user.imageModel; AIPurpose.RANKING -> user.rankingModel }
        return enabled().firstOrNull { it.id == chosen && purpose in it.purposes } ?: default(purpose)
    }

    suspend fun available(purpose: AIPurpose): List<AIModel> = enabled().filter { purpose in it.purposes }.sortedBy { it.id }

    suspend fun bySlug(slug: String, purpose: AIPurpose): AIModel? =
        enabled().firstOrNull { purpose in it.purposes && it.slug == slug }

    suspend fun enabled() = repo.findAll().toList().filter { it.enabled }

    companion object {
        private val I = setOf(AIPurpose.IMAGE)
        private val R = setOf(AIPurpose.RANKING)

        // Prices measured on one dish / one day (14.12), Dec 2026; "≈" = estimated from token prices (OpenRouter reported $0 for Anthropic)
        val SEED = listOf(
            AIModel("google/gemini-nano-banana-3", I, defaultFor = I, note = "≈ $0.037 / фото"),
            AIModel("google/gemini-nano-banana-2.1", I, note = "≈ $0.036 / фото"),
            AIModel("google/gemini-3.1-flash-lite-image", I, note = "≈ $0.034 / фото"),
            AIModel("google/gemini-2.5-flash-image", I, note = "≈ $0.039 / фото"),
            AIModel("google/gemini-3.1-flash-image", I, note = "≈ $0.067 / фото"),
            AIModel("google/gemini-3-pro-image", I, note = "≈ $0.14 / фото"),
            AIModel("black-forest-labs/flux-3-image-klein", I, AIApi.IMAGES, note = "≈ $0.009 / фото"),
            AIModel("black-forest-labs/flux-3-1-image", I, AIApi.IMAGES, note = "≈ $0.015 / фото"),
            AIModel("black-forest-labs/flux.2-pro", I, note = "≈ $0.03 / фото"),
            AIModel("bytedance-seed/seedream-5-0-flash", I, note = "≈ $0.018 / фото"),
            AIModel("microsoft/mai-image-2.7-flash", I, note = "≈ $0.010 / фото"),
            AIModel("qwen/qwen-image-2.1-turbo", I, AIApi.IMAGES, note = "≈ $0.018 / фото"),

            AIModel("google/gemini-3.8-flash", R, defaultFor = R, note = "$0.031 / день · 37 с"),
            AIModel("google/gemini-3.5-flash-lite", R, note = "$0.007 / день · 9 с"),
            AIModel("anthropic/claude-haiku-5.5", R, note = "≈ $0.002 / день · 23 с"),
            AIModel("openai/gpt-5.6-luna", R, note = "$0.004 / день · 20 с"),
            AIModel("deepseek/deepseek-v4.1-flash", R, note = "$0.005 / день · 27 с"),
            AIModel("qwen/qwen3.8-flash", R, note = "$0.007 / день · 138 с"),
            AIModel("anthropic/claude-sonnet-5.5", R, note = "≈ $0.04 / день · 16 с"),
            AIModel("google/gemini-4-hydrogen", R, note = "$0.052 / день · 39 с"),
            AIModel("openai/gpt-5.6-terra", R, note = "$0.039 / день · 21 с"),
            AIModel("anthropic/claude-opus-5.5", R, note = "≈ $0.08 / день · 33 с"),
        )
    }
}
