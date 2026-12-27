package com.nikichxp.food.ai

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.user.*
import kotlinx.coroutines.flow.toList
import org.slf4j.LoggerFactory
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.repository.kotlin.CoroutineCrudRepository
import org.springframework.stereotype.Service
import java.security.MessageDigest
import java.time.Instant

data class DishScore(
    val score: Int = 50,
    val reason: String = "",
    val nameRu: String? = null,
    /** Ingredients of the dish (exactly as the caterer wrote them) the person likes / dislikes. */
    val liked: List<String> = emptyList(),
    val disliked: List<String> = emptyList(),
)

data class Ranking(
    val dishes: Map<String, DishScore> = emptyMap(),
    /** slotId -> dishId the model would pick, balancing kcal/protein targets. */
    val picks: Map<String, String> = emptyMap(),
    val summary: String = "",
    /** Which model produced it and when; filled by the server, not by the model. */
    val model: String? = null,
    val at: Instant? = null,
)

@Document("rankings")
data class StoredRanking(@Id val id: String, val inputHash: String, val model: String, val ranking: Ranking, val at: Instant = Instant.now())

interface RankingRepository : CoroutineCrudRepository<StoredRanking, String>

@Service
class RankingService(
    private val openRouter: OpenRouterClient,
    private val props: AppProperties,
    private val rankings: RankingRepository,
    private val models: AIModelService,
    private val ratings: RatingRepository,
    private val choices: ChoiceRepository,
    private val mapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    suspend fun cached(user: User, day: DayMenu): Ranking? =
        rankings.findById(key(user, day))?.takeIf { it.inputHash == fingerprint(user) }?.view()

    suspend fun rank(user: User, day: DayMenu, force: Boolean = false): Ranking {
        val inputHash = fingerprint(user)
        if (!force) rankings.findById(key(user, day))?.takeIf { it.inputHash == inputHash }?.let { return it.view() }
        val prompt = prompt(user, day)

        val model = models.forUser(user, AIPurpose.RANKING).id
        val message = openRouter.chat(mapOf(
            "model" to model,
            "reasoning" to mapOf("effort" to props.openRouter.reasoningEffort),
            "messages" to listOf(mapOf("role" to "system", "content" to SYSTEM), mapOf("role" to "user", "content" to prompt)),
        ))
        val content = message.path("content").asText()
        val ranking = try {
            mapper.readValue<Ranking>(content.substring(content.indexOf('{'), content.lastIndexOf('}') + 1))
        } catch (e: Exception) {
            log.warn("Unparseable ranking from {}: {}", model, content.take(500))
            throw IllegalStateException("Модель вернула не-JSON, попробуй ещё раз")
        }
        return rankings.save(StoredRanking(key(user, day), inputHash, model, ranking)).view()
    }

    private fun StoredRanking.view() = ranking.copy(model = model, at = at)

    private fun key(user: User, day: DayMenu) = "${user.id}:${day.delivery.date}"

    /**
     * A saved ranking is kept until the user's taste settings actually change (by content: saving the same text
     * again keeps it). Ratings, picks and a model switch don't reset it; "Пересчитать" (force) does.
     */
    private fun fingerprint(user: User): String = with(user.prefs) {
        hash(listOf(RANKING_VERSION, likes.trim(), dislikes.trim(), notes.trim(), targetKcal, targetProtein).joinToString("\u0000"))
    }

    private suspend fun prompt(user: User, day: DayMenu): String {
        val liked = ratings.findByUserId(user.id).toList()
        val history = choices.findTop40ByUserIdOrderByAtDesc(user.id).toList()
        val p = user.prefs
        return buildString {
            appendLine("## Предпочтения")
            appendLine("Любит: ${p.likes.ifBlank { "—" }}")
            appendLine("Не любит: ${p.dislikes.ifBlank { "—" }}")
            appendLine("Заметки: ${p.notes.ifBlank { "—" }}")
            appendLine("Цель на день: ${p.targetKcal?.let { "$it ккал" } ?: "не задана"}, белок ${p.targetProtein?.let { "$it г" } ?: "не задан"}")
            appendLine()
            appendLine("## Оценки прошлых блюд (+1 понравилось, -1 нет; в скобках день, когда ел)")
            if (liked.isEmpty()) appendLine("пока нет")
            // one line per dish with every rating it got, most recently eaten dishes first
            liked.groupBy { normalizeDishName(it.dishName) }.values
                .sortedByDescending { r -> r.maxOf { it.date } }.take(80)
                .forEach { r -> appendLine("${r.sortedBy { it.date }.joinToString(", ") { "${if (it.value > 0) "+1" else "-1"} (${it.date})" }} — ${r.last().dishName}") }
            appendLine()
            appendLine("## Что выбирал раньше (последнее сверху)")
            if (history.isEmpty()) appendLine("пока нет")
            history.forEach { appendLine("${it.date} ${it.slotName}: ${it.dishName}") }
            appendLine()
            appendLine("## Меню на ${day.delivery.date}")
            day.slots.forEach { slot ->
                appendLine("### Слот ${slot.slotId} — ${slot.name}${if (!slot.changeable) " (менять нельзя)" else ""}")
                slot.options.forEach { d ->
                    append("- id=${d.id} | ${d.name} | ${d.kcal} ккал, Б ${d.protein.toInt()} Ж ${d.fat.toInt()} У ${d.carbs.toInt()}")
                    d.variant?.let { append(" | линия: $it") }
                    d.communityScore?.let { append(" | рейтинг клиентов ${it.toInt()}%") }
                    if (d.id == slot.currentDishId) append(" | СЕЙЧАС ВЫБРАНО")
                    appendLine()
                    appendLine("  состав: ${d.ingredients.joinToString(", ")}")
                }
            }
        }
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        /** Bump when the answer format changes: saved rankings without the new fields get recomputed once. */
        private const val RANKING_VERSION = 2
        private val SYSTEM = """
            Ты помогаешь человеку выбрать блюда кейтеринга на день. Для КАЖДОГО блюда оцени, насколько оно ему
            понравится (score 0..100), опираясь на явные предпочтения, оценки прошлых блюд и историю выборов.
            Отдельно предложи по одному блюду на слот (picks) так, чтобы сумма за день была близка к цели по
            калориям и белку (если цель задана), но вкус важнее. Рейтинг клиентов — слабый сигнал.
            reason — до 12 слов по-русски, почему понравится или нет. nameRu — короткий перевод названия на русский.
            liked / disliked — ингредиенты блюда из его состава (строки слово в слово как в составе), которые
            человек явно любит / не любит по предпочтениям и заметкам; нейтральные не включай, пустой список — ок.
            Ответь ТОЛЬКО JSON без markdown:
            {"dishes":{"<id блюда>":{"score":0,"reason":"","nameRu":"","liked":[],"disliked":[]}},"picks":{"<id слота>":"<id блюда>"},"summary":"1-2 предложения про день"}
        """.trimIndent()
    }
}
