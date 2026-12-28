package com.nikichxp.food.ai.ranking

data class NutritionTarget(val kcal: Double?, val protein: Double?) {
    fun share(part: Double) = NutritionTarget(kcal?.times(part), protein?.times(part))

    fun fit(kcal: Double, protein: Double): Double? = listOfNotNull(
        this.kcal?.takeIf { it > 0 }?.let { 100 * minOf(kcal, it) / maxOf(kcal, it) },
        this.protein?.takeIf { it > 0 }?.let { 100 * minOf(protein, it) / it },
    ).takeIf { it.isNotEmpty() }?.average()
}
