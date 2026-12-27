package com.nikichxp.food.favorites

import java.time.LocalDate

data class OrderedDish(val name: String, val nameRu: String?, val imageUrl: String?, val meals: Map<String, Int>, val lastDate: LocalDate?) {
    val total get() = meals.values.sum()

    companion object {
        fun neverDelivered(name: String) = OrderedDish(name, nameRu = null, imageUrl = null, meals = emptyMap(), lastDate = null)
    }
}
