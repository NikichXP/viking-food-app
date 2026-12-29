package com.nikichxp.food.ai.ranking

import com.nikichxp.food.provider.Dish
import com.nikichxp.food.user.Choice
import com.nikichxp.food.user.Rating
import com.nikichxp.food.user.normalizeDishName

class TasteHistory(ratings: List<Rating> = emptyList(), val choicesLatestFirst: List<Choice> = emptyList()) {
    val ratingsByDish = ratings.groupBy { normalizeDishName(it.dishName) }
    private val timesChosen = choicesLatestFirst.groupingBy { normalizeDishName(it.dishName) }.eachCount()

    fun score(dish: Dish): Double {
        val name = normalizeDishName(dish.name)
        val ownRatings = ratingsByDish[name].orEmpty().map { (if (it.value > 0) 100.0 else 0.0) to OWN_RATING_WEIGHT }
        val ownChoices = 100.0 to OWN_CHOICE_WEIGHT * (timesChosen[name] ?: 0)
        val community = dish.communityScore?.let { it.coerceIn(0.0, 100.0) to COMMUNITY_WEIGHT }
        return weightedAverage(ownRatings + listOfNotNull(NEUTRAL to NEUTRAL_WEIGHT, ownChoices, community))
    }

    private fun weightedAverage(valuesToWeights: List<Pair<Double, Double>>) =
        valuesToWeights.sumOf { (value, weight) -> value * weight } / valuesToWeights.sumOf { (_, weight) -> weight }

    companion object {
        private const val NEUTRAL = 50.0
        private const val NEUTRAL_WEIGHT = 1.0
        private const val COMMUNITY_WEIGHT = 1.0
        private const val OWN_RATING_WEIGHT = 2.0
        private const val OWN_CHOICE_WEIGHT = 0.5
    }
}
