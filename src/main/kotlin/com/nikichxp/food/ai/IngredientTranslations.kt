package com.nikichxp.food.ai

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.repository.kotlin.CoroutineCrudRepository
import org.springframework.stereotype.Service

/** Caterer's ingredient name (Polish, exactly as the caterer writes it) -> short Russian translation. */
@Document("ingredient_translations")
data class IngredientTranslation(@Id val id: String, val ru: String)

interface IngredientTranslationRepository : CoroutineCrudRepository<IngredientTranslation, String>

/** Ingredient names are shared by everyone and rarely new, so each is translated once and kept in Mongo. */
@Service
class IngredientTranslations(
    private val repo: IngredientTranslationRepository,
    private val openRouter: OpenRouterClient,
    private val mapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    // one translation call at a time: the day view and a choice can ask for the same new words together
    private val lock = Mutex()

    /** Known translations for [names]; missing ones are translated by [MODEL] first. A failed call just leaves them out. */
    suspend fun translate(names: Collection<String>): Map<String, String> {
        val wanted = names.filter { it.isNotBlank() }.toSet()
        if (wanted.isEmpty()) return emptyMap()
        val known = repo.findAllById(wanted).toList().associate { it.id to it.ru }.toMutableMap()
        val missing = wanted - known.keys
        if (missing.isEmpty()) return known
        lock.withLock {
            val stillMissing = missing - repo.findAllById(missing).toList().onEach { known[it.id] = it.ru }.map { it.id }.toSet()
            val parallel = Semaphore(PARALLEL)
            known += coroutineScope {
                stillMissing.chunked(BATCH).map { batch ->
                    async {
                        parallel.withPermit {
                            try {
                                val fresh = ask(batch).filterKeys { it in batch }.filterValues { it.isNotBlank() }.mapValues { it.value.trim() }
                                repo.saveAll(fresh.map { (pl, ru) -> IngredientTranslation(pl, ru) }).toList()
                                fresh
                            } catch (e: Exception) {
                                log.warn("Ingredient translation failed for {} names: {}", batch.size, e.message)
                                emptyMap()
                            }
                        }
                    }
                }.awaitAll().fold(emptyMap<String, String>()) { acc, m -> acc + m }
            }
        }
        return known
    }

    private suspend fun ask(batch: List<String>): Map<String, String> {
        val message = openRouter.chat(mapOf(
            "model" to MODEL,
            "messages" to listOf(
                mapOf("role" to "system", "content" to SYSTEM),
                mapOf("role" to "user", "content" to batch.joinToString("\n")),
            ),
        ))
        val content = message.path("content").asText()
        return mapper.readValue(content.substring(content.indexOf('{'), content.lastIndexOf('}') + 1))
    }

    companion object {
        const val MODEL = "anthropic/claude-haiku-5.5"
        private const val BATCH = 20
        private const val PARALLEL = 4
        private val SYSTEM = """
            Переведи названия ингредиентов из польского меню кейтеринга на русский: коротко, как в составе блюда,
            в нижнем регистре, проценты и уточнения сохраняй. Каждая строка запроса — одно название.
            Ответь ТОЛЬКО JSON-объектом без markdown: {"<строка запроса слово в слово>":"<перевод>"}.
        """.trimIndent()
    }
}
