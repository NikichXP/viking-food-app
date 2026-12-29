package com.nikichxp.food.provider

import java.time.LocalDate

interface CateringProvider {
    val id: String

    fun logout(login: String)

    suspend fun listOrders(account: ProviderAccount): List<OrderSummary>

    suspend fun deliveries(account: ProviderAccount, orderIds: List<String>): List<DeliveryRef>

    suspend fun dayMenu(account: ProviderAccount, delivery: DeliveryRef): DayMenu

    suspend fun choose(account: ProviderAccount, delivery: DeliveryRef, slotId: String, dishId: String)

    suspend fun unratedMeals(account: ProviderAccount, deliveries: List<DeliveryRef>): List<DeliveredMeal>

    suspend fun rate(account: ProviderAccount, mealId: Long, liked: Boolean)
}

data class ProviderAccount(val login: String, val password: String?)

data class OrderSummary(val id: String, val title: String, val dateFrom: LocalDate, val dateTo: LocalDate)

data class DeliveryRef(val orderId: String, val deliveryId: String, val date: LocalDate)

data class DayMenu(val delivery: DeliveryRef, val slots: List<MealSlot>)

data class DeliveredMeal(val mealId: Long, val date: LocalDate, val slotName: String, val dish: Dish)

data class MealSlot(
    val slotId: String,
    val name: String,
    val priority: Int,
    val currentDishId: String,
    val changeable: Boolean,
    val options: List<Dish>,
) {
    val currentDish get() = options.first { it.id == currentDishId }
}

data class Dish(
    val id: String,
    val name: String,
    val kcal: Int,
    val protein: Double,
    val fat: Double,
    val carbs: Double,
    val weightG: Int?,
    val ingredients: List<String>,
    val allergens: List<String>,
    val variant: String?,
    val communityScore: Double?,
    val imageUrl: String?,
)

class ProviderException(message: String) : RuntimeException(message)

class ProviderSessionExpired : RuntimeException("Сессия Kuchnia Vikinga истекла — введи пароль заново в Настройках")
