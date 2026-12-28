package com.nikichxp.food.ai.ranking

import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.Dish
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.Preferences
import com.nikichxp.food.user.ScoreWeights
import kotlin.math.roundToInt

class HybridRanking(
    private val day: DayMenu,
    prefs: Preferences,
    private val weights: ScoreWeights,
    private val aiScores: Map<String, DishScore>,
    private val favorites: Map<String, String>,
    history: TasteHistory,
) {
    private val dayTarget = NutritionTarget(prefs.targetKcal?.toDouble(), prefs.targetProtein?.toDouble())
    private val averageKcal = day.slots.associate { slot -> slot.slotId to slot.options.map { it.kcal }.average() }
    private val historyByDishId = day.slots.flatMap(::scored).associate { it.id to history.score(it) }
    private val weightsWithoutNutrition = weights.withoutNutrition()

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
            score = total(ai(dish), history(dish), nutrition).roundToInt(),
            parts = parts(ai(dish), history(dish), nutrition),
        )
    }

    private fun dayScore(menu: List<Dish>, alreadyDecided: List<Dish>): Double {
        val eaten = menu + alreadyDecided
        return total(
            menu.map(::ai).average(),
            menu.map(::history).average(),
            dayTarget.fit(eaten.sumOf { it.kcal }.toDouble(), eaten.sumOf { it.protein }),
        )
    }

    private fun total(ai: Double, history: Double, nutrition: Double?): Double {
        val applied = appliedWeights(nutrition)
        return (ai * applied.ai + history * applied.history + (nutrition ?: 0.0) * applied.nutrition) / 100
    }

    private fun parts(ai: Double, history: Double, nutrition: Double?): ScoreParts {
        val applied = appliedWeights(nutrition)
        return ScoreParts(
            ScorePart(ai.roundToInt(), applied.ai),
            ScorePart(history.roundToInt(), applied.history),
            nutrition?.let { ScorePart(it.roundToInt(), applied.nutrition) },
        )
    }

    private fun appliedWeights(nutrition: Double?) = if (nutrition == null) weightsWithoutNutrition else weights

    private fun ai(dish: Dish) = aiScores.getValue(dish.id).score.coerceIn(0, 100).toDouble()

    private fun history(dish: Dish) = historyByDishId.getValue(dish.id)

    companion object {
        private const val DISHES_TRIED_PER_MEAL = 6
    }
}
