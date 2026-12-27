package com.nikichxp.food

import com.nikichxp.food.ai.ranking.RankingService.Companion.slotsToRank
import com.nikichxp.food.favorites.DeliveryHistoryService.Companion.countDishes
import com.nikichxp.food.favorites.FavoriteService.Companion.favoritePicks
import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.DeliveryRef
import com.nikichxp.food.provider.Dish
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.EatenDay
import com.nikichxp.food.user.EatenMeal
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

class FavoritesTest {
    private fun slot(name: String, vararg dishes: String, changeable: Boolean = true) = MealSlot(
        slotId = "id-$name", name = name, priority = 0, currentDishId = "$name/${dishes.first()}", changeable = changeable,
        options = dishes.map { Dish("$name/$it", it, 500, 30.0, 10.0, 50.0, null, emptyList(), emptyList(), null, null, null) },
    )

    private fun menu(vararg slots: MealSlot) = DayMenu(DeliveryRef("o", "d", LocalDate.of(2026, 12, 29)), slots.toList())

    private fun eaten(day: Int, vararg meals: Pair<String, String>) =
        EatenDay("$day", 1, "o", LocalDate.of(2026, 12, day), meals.map { (slot, dish) -> EatenMeal(slot, dish, null, null) })

    private val history = countDishes(listOf(
        eaten(1, "Obiad" to "Kurczak Tso", "Kolacja" to "Pesto"),
        eaten(3, "Obiad" to "Pesto", "Kolacja" to "kurczak  TSO "),
        eaten(2, "Obiad" to "Kurczak Tso", "Kolacja" to "Zupa"),
    ))

    @Test
    fun `counts a dish across meals whatever the spelling`() {
        val tso = history.getValue("kurczak tso")
        assertThat(tso.total).isEqualTo(3)
        assertThat(tso.meals.toList()).containsExactly("Obiad" to 2, "Kolacja" to 1)
        assertThat(tso.lastDate).isEqualTo(LocalDate.of(2026, 12, 3))
    }

    @Test
    fun `the same favorite is picked for lunch and dinner`() {
        val picks = favoritePicks(menu(slot("Obiad", "Zupa", "Kurczak Tso"), slot("Kolacja", "Wrap", "Kurczak Tso")), setOf("kurczak tso"), history)
        assertThat(picks).isEqualTo(mapOf("id-Obiad" to "Obiad/Kurczak Tso", "id-Kolacja" to "Kolacja/Kurczak Tso"))
    }

    @Test
    fun `of two favorites the most ordered wins unless the other is already chosen`() {
        val names = setOf("kurczak tso", "pesto")
        assertThat(favoritePicks(menu(slot("Obiad", "Zupa", "Pesto", "Kurczak Tso")), names, history)).containsValue("Obiad/Kurczak Tso")
        assertThat(favoritePicks(menu(slot("Obiad", "Pesto", "Kurczak Tso")), names, history)).containsValue("Obiad/Pesto")
    }

    @Test
    fun `the AI gets only the meals without a favorite`() {
        val day = menu(slot("1", "a", "b"), slot("2", "a", "b"), slot("3", "a", "b"), slot("4", "a", "b"), slot("5", "a", "b"))
        fun left(favorites: Set<String>, covered: Set<String> = emptySet()) = slotsToRank(day, favorites, covered).map { it.name }
        assertThat(left(setOf("id-2", "id-4"))).containsExactly("1", "3", "5")
        assertThat(left(setOf("id-2"), covered = setOf("1", "3", "5"))).containsExactly("4")
        assertThat(left(day.slots.map { it.slotId }.toSet())).isEmpty()
        assertThat(slotsToRank(menu(slot("1", "a", changeable = false)), emptySet(), emptySet())).isEmpty()
    }
}
