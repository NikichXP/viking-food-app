package com.nikichxp.food.ai.ranking

import java.time.Instant

data class Ranking(
    val dishes: Map<String, DishScore> = emptyMap(),
    val picks: Map<String, String> = emptyMap(),
    val unranked: List<String> = emptyList(),
    val model: String? = null,
    val at: Instant? = null,
)
