package com.nikichxp.food.ai.ranking

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.nikichxp.food.ai.AIModelService
import com.nikichxp.food.ai.AIPurpose
import com.nikichxp.food.ai.OpenRouterClient
import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.User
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
    private val mapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    suspend fun cached(user: User, day: DayMenu, favorites: Map<String, String>): Ranking? =
        saved(user, day)?.takeIf { slotsToRank(day, favorites.keys, it.coveredSlots(day)).isEmpty() }?.view()

    suspend fun namesRu(user: User, date: LocalDate): Map<String, String> =
        rankingsRepo.findById("${user.id}:$date")?.ranking?.dishes.orEmpty()
            .mapNotNull { (id, d) -> d.nameRu?.let { id to it } }.toMap()

    suspend fun rank(user: User, day: DayMenu, favorites: Map<String, String>, force: Boolean = false, askSlotId: String? = null): Ranking {
        val inputHash = tasteFingerprint(user)
        val saved = saved(user, day)
        val slots = if (askSlotId != null) day.slots.filter { it.slotId == askSlotId && it.changeable }
        else slotsToRank(day, favorites.keys, if (force) emptySet() else saved?.coveredSlots(day).orEmpty())
        if (slots.isEmpty()) return saved?.view() ?: Ranking()
        val base = saved.takeIf { !force || askSlotId != null }
        val messages = promptFactory.messages(user, day, slots, decided = base?.ranking?.picks.orEmpty() + favorites)

        val aiModel = aiModelService.forUser(user, AIPurpose.RANKING)
        val model = aiModel.id
        val message = openRouterClient.chat(mapOf(
            "model" to model,
            "provider" to mapOf("zdr" to aiModel.zeroDataRetentionOnly),
            "reasoning" to mapOf("effort" to props.openRouter.reasoningEffort),
            "messages" to messages,
        ))
        val content = message.path("content").asText()
        val ranking = try {
            mapper.readValue<Ranking>(content.substring(content.indexOf('{'), content.lastIndexOf('}') + 1))
        } catch (e: Exception) {
            log.warn("Unparseable ranking from {}: {}", model, content.take(500))
            throw IllegalStateException("Модель вернула не-JSON, попробуй ещё раз")
        }
        val asked = slots.map { it.slotId }.toSet()
        val merged = Ranking(
            dishes = base?.ranking?.dishes.orEmpty() + ranking.dishes,
            picks = base?.ranking?.picks.orEmpty() + ranking.picks.filterKeys { it in asked },
            summary = ranking.summary,
        )
        return rankingsRepo.save(StoredRanking(key(user, day), inputHash, model, merged,
            slots = base?.coveredSlots(day).orEmpty() + slots.map { it.name })).view()
    }

    private suspend fun saved(user: User, day: DayMenu) = rankingsRepo.findById(key(user, day))?.takeIf { it.inputHash == tasteFingerprint(user) }

    private fun StoredRanking.coveredSlots(day: DayMenu): Set<String> = slots ?: day.slots.map { it.name }.toSet()

    private fun StoredRanking.view() = ranking.copy(model = model, at = at)

    private fun key(user: User, day: DayMenu) = "${user.id}:${day.delivery.date}"

    private fun tasteFingerprint(user: User): String = with(user.prefs) {
        hash(listOf(ANSWER_FORMAT_VERSION, likes.trim(), dislikes.trim(), notes.trim(), targetKcal, targetProtein).joinToString("\u0000"))
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        fun slotsToRank(day: DayMenu, favoriteSlotIds: Set<String>, covered: Set<String>): List<MealSlot> =
            day.slots.filter { it.slotId !in favoriteSlotIds && it.name !in covered }.takeIf { left -> left.any { it.changeable } }.orEmpty()

        private const val ANSWER_FORMAT_VERSION = 2
    }
}
