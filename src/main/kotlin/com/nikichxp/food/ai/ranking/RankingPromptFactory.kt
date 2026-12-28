package com.nikichxp.food.ai.ranking

import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.User
import org.springframework.stereotype.Component

@Component
class RankingPromptFactory {
    fun messages(user: User, day: DayMenu, slots: List<MealSlot>, history: TasteHistory): Map<MealSlot, List<Map<String, String>>> {
        val taste = taste(user, history)
        return slots.associateWith { slot ->
            listOf(
                mapOf("role" to "system", "content" to SYSTEM),
                mapOf("role" to "user", "content" to taste + menu(day, slot)),
            )
        }
    }

    private fun taste(user: User, history: TasteHistory): String {
        val p = user.prefs
        return buildString {
            appendLine("## Предпочтения")
            appendLine("Любит: ${p.likes.ifBlank { "—" }}")
            appendLine("Не любит: ${p.dislikes.ifBlank { "—" }}")
            appendLine("Заметки: ${p.notes.ifBlank { "—" }}")
            appendLine()
            appendLine("## Оценки прошлых блюд (+1 понравилось, -1 нет; в скобках день, когда ел)")
            if (history.ratingsByDish.isEmpty()) appendLine("пока нет")
            history.ratingsByDish.values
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
            if (history.choicesLatestFirst.isEmpty()) appendLine("пока нет")
            history.choicesLatestFirst.forEach { appendLine("${it.date} ${it.slotName}: ${it.dishName}") }
            appendLine()
        }
    }

    private fun menu(day: DayMenu, slot: MealSlot) = buildString {
        appendLine("## ${slot.name}, меню на ${day.delivery.date}")
        slot.options.forEach { d ->
            append("- id=${d.id} | ${d.name} | ${d.kcal} ккал, Б ${d.protein.toInt()} Ж ${d.fat.toInt()} У ${d.carbs.toInt()}")
            d.variant?.let { append(" | линия: $it") }
            appendLine()
            appendLine("  состав: ${d.ingredients.joinToString(", ")}")
        }
    }

    companion object {
        private val SYSTEM = """
            Ты помогаешь человеку выбрать блюдо кейтеринга на один приём пищи. Для КАЖДОГО блюда оцени, насколько
            оно ему понравится (score 0..100), опираясь на явные предпочтения, оценки прошлых блюд и историю выборов.
            Оценивай только вкус: цели по калориям и белку программа считает сама. КБЖУ учитывай, только если человек
            сам пишет об этом в предпочтениях или заметках (например, «на ужин что-то лёгкое»).
            reason — до 12 слов по-русски, почему понравится или нет. nameRu — короткий перевод названия на русский.
            liked / disliked — ингредиенты блюда из его состава (строки слово в слово как в составе), которые
            человек явно любит / не любит по предпочтениям и заметкам; нейтральные не включай, пустой список — ок.
            Ответь ТОЛЬКО JSON без markdown:
            {"dishes":{"<id блюда>":{"score":0,"reason":"","nameRu":"","liked":[],"disliked":[]}}}
        """.trimIndent()
    }
}
