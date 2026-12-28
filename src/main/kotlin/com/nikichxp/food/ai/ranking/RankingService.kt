package com.nikichxp.food.ai.ranking

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.nikichxp.food.ai.AIModel
import com.nikichxp.food.ai.AIModelService
import com.nikichxp.food.ai.AIPurpose
import com.nikichxp.food.ai.OpenRouterClient
import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.security.MessageDigest
import java.time.LocalDate

@Service
class RankingService(
    private val openRouterClient: OpenRouterClient,
    private val props: AppProperties,
    private val rankingsRepo: RankingRepository,
    private val aiModelService: AIModelService,
    private val promptFactory: RankingPromptFactory,
    private val tasteHistory: TasteHistoryService,
    private val mapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    suspend fun cached(user: User, day: DayMenu, favorites: Map<String, String>): Ranking? =
        saved(user, day)?.takeIf { slotsToRank(day, favorites.keys, it.coveredSlots(day)).isEmpty() }?.view(user, day, favorites, tasteHistory.before(user, day))

    suspend fun namesRu(user: User, date: LocalDate): Map<String, String> =
        rankingsRepo.findById("${user.id}:$date")?.ranking?.dishes.orEmpty()
            .mapNotNull { (id, d) -> d.nameRu?.let { id to it } }.toMap()

    suspend fun rank(user: User, day: DayMenu, favorites: Map<String, String>, force: Boolean = false, askSlotId: String? = null): Ranking {
        val saved = saved(user, day)
        val slots = if (askSlotId != null) day.slots.filter { it.slotId == askSlotId && it.changeable }
        else slotsToRank(day, favorites.keys, if (force) emptySet() else saved?.coveredSlots(day).orEmpty())
        val history = tasteHistory.before(user, day)
        if (slots.isEmpty()) return saved?.view(user, day, favorites, history) ?: Ranking()
        val stillCovered = if (force && askSlotId == null) emptySet() else saved?.coveredSlots(day).orEmpty()

        val aiModel = aiModelService.forUser(user, AIPurpose.RANKING)
        val answers = askPerSlot(aiModel, promptFactory.messages(user, day, slots, history))
        val answered = answers.filterValues { it.isSuccess }
        if (answered.isEmpty()) answers.values.first().getOrThrow()

        val dishes = saved?.ranking?.dishes.orEmpty() + answered.values.flatMap { it.getOrThrow().toList() }
        val stored = rankingsRepo.save(StoredRanking(key(user, day), tasteFingerprint(user), aiModel.id, Ranking(dishes),
            slots = stillCovered + answered.keys.map { it.name }))
        return stored.view(user, day, favorites, history).copy(unranked = (answers.keys - answered.keys).map { it.name })
    }

    private suspend fun askPerSlot(model: AIModel, messages: Map<MealSlot, List<Map<String, String>>>): Map<MealSlot, Result<Map<String, DishScore>>> =
        coroutineScope {
            messages.map { (slot, slotMessages) -> async { slot to tryAsk(model, slot, slotMessages) } }.awaitAll().toMap()
        }

    private suspend fun tryAsk(model: AIModel, slot: MealSlot, messages: List<Map<String, String>>): Result<Map<String, DishScore>> =
        try {
            Result.success(ask(model, slot, messages))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("No ranking for {} from {}: {}", slot.name, model.id, e.message)
            Result.failure(e)
        }

    private suspend fun ask(model: AIModel, slot: MealSlot, messages: List<Map<String, String>>): Map<String, DishScore> {
        val message = openRouterClient.chat(mapOf(
            "model" to model.id,
            "provider" to mapOf("zdr" to model.zeroDataRetentionOnly),
            "reasoning" to mapOf("effort" to props.openRouter.reasoningEffort),
            "messages" to messages,
        ))
        val content = message.path("content").asText()
        val ranking = try {
            mapper.readValue<Ranking>(content.substring(content.indexOf('{'), content.lastIndexOf('}') + 1))
        } catch (e: Exception) {
            log.warn("Unparseable ranking from {}: {}", model.id, content.take(500))
            throw IllegalStateException("Модель вернула не-JSON, попробуй ещё раз")
        }
        val offered = slot.options.map { it.id }.toSet()
        return ranking.dishes.filterKeys { it in offered }.ifEmpty { error("Модель не оценила ни одного блюда, попробуй ещё раз") }
    }

    private suspend fun saved(user: User, day: DayMenu) = rankingsRepo.findById(key(user, day))?.takeIf { it.inputHash == tasteFingerprint(user) }

    private fun StoredRanking.coveredSlots(day: DayMenu): Set<String> = slots ?: day.slots.map { it.name }.toSet()

    private fun StoredRanking.view(user: User, day: DayMenu, favorites: Map<String, String>, history: TasteHistory): Ranking {
        val hybrid = HybridRanking(day, user.prefs, user.scoreWeights, ranking.dishes, favorites, history)
        return Ranking(hybrid.dishes(), hybrid.picks(), model = model, at = at)
    }

    private fun key(user: User, day: DayMenu) = "${user.id}:${day.delivery.date}"

    private fun tasteFingerprint(user: User): String = with(user.prefs) {
        hash(listOf(ANSWER_FORMAT_VERSION, likes.trim(), dislikes.trim(), notes.trim()).joinToString("\u0000"))
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        fun slotsToRank(day: DayMenu, favoriteSlotIds: Set<String>, covered: Set<String>): List<MealSlot> =
            day.slots.filter { it.slotId !in favoriteSlotIds && it.name !in covered }.takeIf { left -> left.any { it.changeable } }.orEmpty()

        private const val ANSWER_FORMAT_VERSION = 3
    }
}
