package com.nikichxp.food.ai.ranking

import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.ChoiceRepository
import com.nikichxp.food.user.RatingRepository
import com.nikichxp.food.user.User
import com.nikichxp.food.user.normalizeDishName
import kotlinx.coroutines.flow.toList
import org.springframework.stereotype.Component

@Component
class RankingPromptFactory(
    private val ratingsRepo: RatingRepository,
    private val choicesRepo: ChoiceRepository,
) {
    suspend fun messages(
        user: User,
        day: DayMenu,
        slots: List<MealSlot>,
        decided: Map<String, String>
    ): List<Map<String, String>> = listOf(
        mapOf("role" to "system", "content" to SYSTEM),
        mapOf("role" to "user", "content" to prompt(user, day, slots, decided)),
    )

    private suspend fun prompt(user: User, day: DayMenu, slots: List<MealSlot>, decided: Map<String, String>): String {
        val liked = ratingsRepo.findByUserId(user.id).toList()
        val choicesForOtherDays = choicesRepo.findTop40ByUserIdOrderByAtDesc(user.id).toList()
            .filter { it.date != day.delivery.date.toString() }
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
            liked.groupBy { normalizeDishName(it.dishName) }.values
                .sortedByDescending { r -> r.maxOf { it.date } }.take(80)
                .forEach { r ->
                    appendLine(
                        "${
                            r.sortedBy { it.date }
                                .joinToString(", ") { "${if (it.value > 0) "+1" else "-1"} (${it.date})" }
                        } — ${r.last().dishName}"
                    )
                }
            appendLine()
            appendLine("## Что выбирал раньше (последнее сверху)")
            if (choicesForOtherDays.isEmpty()) appendLine("пока нет")
            choicesForOtherDays.forEach { appendLine("${it.date} ${it.slotName}: ${it.dishName}") }
            appendLine()
            appendLine("## Меню на ${day.delivery.date}")
            day.slots.forEach { slot ->
                if (slot !in slots) {
                    val d = slot.options.find { it.id == decided[slot.slotId] }
                        ?: slot.currentDish
                    appendLine("### ${slot.name} — уже решено: ${d.name} | ${d.kcal} ккал, Б ${d.protein.toInt()} Ж ${d.fat.toInt()} У ${d.carbs.toInt()}")
                    return@forEach
                }
                appendLine("### Слот ${slot.slotId} — ${slot.name}${if (!slot.changeable) " (менять нельзя)" else ""}")
                slot.options.forEach { d ->
                    append("- id=${d.id} | ${d.name} | ${d.kcal} ккал, Б ${d.protein.toInt()} Ж ${d.fat.toInt()} У ${d.carbs.toInt()}")
                    d.variant?.let { append(" | линия: $it") }
                    d.communityScore?.let { append(" | рейтинг клиентов ${it.toInt()}%") }
                    appendLine()
                    appendLine("  состав: ${d.ingredients.joinToString(", ")}")
                }
            }
        }
    }

    companion object {
        private val SYSTEM = """
            Ты помогаешь человеку выбрать блюда кейтеринга на день. Для КАЖДОГО блюда оцени, насколько оно ему
            понравится (score 0..100), опираясь на явные предпочтения, оценки прошлых блюд и историю выборов.
            Отдельно предложи по одному блюду на слот (picks) так, чтобы сумма за день была близка к цели по
            калориям и белку (если цель задана), но вкус важнее. Рейтинг клиентов — слабый сигнал.
            Приёмы с пометкой «уже решено» не оценивай, но учитывай их калории и белок в сумме за день.
            reason — до 12 слов по-русски, почему понравится или нет. nameRu — короткий перевод названия на русский.
            liked / disliked — ингредиенты блюда из его состава (строки слово в слово как в составе), которые
            человек явно любит / не любит по предпочтениям и заметкам; нейтральные не включай, пустой список — ок.
            Ответь ТОЛЬКО JSON без markdown:
            {"dishes":{"<id блюда>":{"score":0,"reason":"","nameRu":"","liked":[],"disliked":[]}},"picks":{"<id слота>":"<id блюда>"},"summary":"1-2 предложения про день"}
        """.trimIndent()
    }
}
