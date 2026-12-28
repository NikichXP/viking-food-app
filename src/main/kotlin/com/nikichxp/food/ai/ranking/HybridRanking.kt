package com.nikichxp.food.ai.ranking

import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.Dish
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.Preferences
import kotlin.math.roundToInt

class HybridRanking(
    private val day: DayMenu,
    prefs: Preferences,
    private val aiScores: Map<String, DishScore>,
    private val favorites: Map<String, String>,
    private val history: TasteHistory,
) {
    private val dayTarget = NutritionTarget(prefs.targetKcal?.toDouble(), prefs.targetProtein?.toDouble())
    private val averageKcal = day.slots.associate { slot -> slot.slotId to slot.options.map { it.kcal }.average() }
    private val tasteByDishId = day.slots.flatMap(::scored).associate { it.id to taste(it) }

    fun dishes(): Map<String, DishScore> = day.slots.flatMap { slot -> scored(slot).map { it.id to score(slot, it) } }.toMap()

    fun picks(): Map<String, String> {
        val (covered, open) = day.slots.filter { it.changeable && scored(it).isNotEmpty() }.partition { it.slotId in favorites }
        val alreadyDecided = (day.slots - open.toSet()).map { slot -> slot.options.find { it.id == favorites[slot.slotId] } ?: slot.currentDish }
        val menus = open.map(::bestDishes).fold(listOf(emptyList<Dish>())) { menus, dishes -> menus.flatMap { menu -> dishes.map { menu + it } } }
        val bestMenu = menus.maxBy { dayScore(it, alreadyDecided) }
        return open.map { it.slotId }.zip(bestMenu.map { it.id }).toMap() +
            covered.associate { it.slotId to bestDishes(it).first().id }
    }

    private fun scored(slot: MealSlot) = slot.options.filter { it.id in aiScores }

    private fun bestDishes(slot: MealSlot) = scored(slot).sortedByDescending { score(slot, it).score }.take(DISHES_TRIED_PER_MEAL)

    private fun score(slot: MealSlot, dish: Dish): DishScore {
        val nutrition = dayTarget.share(averageKcal.getValue(slot.slotId) / averageKcal.values.sum()).fit(dish.kcal.toDouble(), dish.protein)
        return aiScores.getValue(dish.id).copy(
            score = withNutrition(tasteByDishId.getValue(dish.id), nutrition).roundToInt(),
            parts = parts(ai(dish), history.score(dish), nutrition),
        )
    }

    private fun parts(ai: Double, history: Double, nutrition: Double?): ScoreParts {
        val totalWeight = AI_WEIGHT + HISTORY_WEIGHT + if (nutrition == null) 0.0 else NUTRITION_WEIGHT
        fun part(score: Double, weight: Double) = ScorePart(score.roundToInt(), (100 * weight / totalWeight).roundToInt())
        return ScoreParts(part(ai, AI_WEIGHT), part(history, HISTORY_WEIGHT), nutrition?.let { part(it, NUTRITION_WEIGHT) })
    }

    private fun dayScore(menu: List<Dish>, alreadyDecided: List<Dish>): Double {
        val eaten = menu + alreadyDecided
        return withNutrition(
            menu.map { tasteByDishId.getValue(it.id) }.average(),
            dayTarget.fit(eaten.sumOf { it.kcal }.toDouble(), eaten.sumOf { it.protein }),
        )
    }

    private fun taste(dish: Dish) = weightedAverage(listOf(ai(dish) to AI_WEIGHT, history.score(dish) to HISTORY_WEIGHT))

    private fun ai(dish: Dish) = aiScores.getValue(dish.id).score.coerceIn(0, 100).toDouble()

    private fun withNutrition(taste: Double, nutrition: Double?) =
        weightedAverage(listOfNotNull(taste to AI_WEIGHT + HISTORY_WEIGHT, nutrition?.let { it to NUTRITION_WEIGHT }))

    companion object {
        private const val AI_WEIGHT = 0.6
        private const val HISTORY_WEIGHT = 0.3
        private const val NUTRITION_WEIGHT = 0.1

        private const val DISHES_TRIED_PER_MEAL = 6
    }
}
