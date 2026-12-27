package com.nikichxp.food.ai.ranking

data class DishScore(
    val score: Int = 50,
    val reason: String = "",
    val nameRu: String? = null,
    val liked: List<String> = emptyList(),
    val disliked: List<String> = emptyList(),
)