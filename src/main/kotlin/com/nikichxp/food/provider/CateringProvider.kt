package com.nikichxp.food.provider

import java.time.LocalDate

/** A catering company whose per-day menu can be read and changed. */
interface CateringProvider {
    val id: String

    /** Drops the cached session so the next call logs in with the given password. */
    fun logout(login: String)

    suspend fun listOrders(account: ProviderAccount): List<OrderSummary>

    /** Delivery dates of the given orders (past ones included, to rate them). */
    suspend fun deliveries(account: ProviderAccount, orderIds: List<String>): List<DeliveryRef>

    suspend fun dayMenu(account: ProviderAccount, delivery: DeliveryRef): DayMenu

    suspend fun choose(account: ProviderAccount, delivery: DeliveryRef, slotId: String, dishId: String)
}

/** [password] is null when the user chose not to store it: only a live caterer session can be used then. */
data class ProviderAccount(val login: String, val password: String?)

data class OrderSummary(val id: String, val title: String, val dateFrom: LocalDate, val dateTo: LocalDate)

data class DeliveryRef(val orderId: String, val deliveryId: String, val date: LocalDate)

data class DayMenu(val delivery: DeliveryRef, val slots: List<MealSlot>)

data class MealSlot(
    /** Provider id of the meal in the delivery (what gets switched). */
    val slotId: String,
    val name: String,
    val priority: Int,
    val currentDishId: String,
    val changeable: Boolean,
    /** Always contains the current dish. */
    val options: List<Dish>,
)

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
    /** Which of the caterer's diets the dish comes from, e.g. "Dieta Low Carb". */
    val variant: String?,
    /** Caterer's community rating, 0..100. */
    val communityScore: Double?,
    val imageUrl: String?,
)

class ProviderException(message: String) : RuntimeException(message)

/** No live session and no stored password: the user has to log in to the caterer again. */
class ProviderSessionExpired : RuntimeException("Сессия Kuchnia Vikinga истекла — введи пароль заново в Настройках")
