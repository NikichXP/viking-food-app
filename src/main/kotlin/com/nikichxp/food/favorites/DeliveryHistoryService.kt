package com.nikichxp.food.favorites

import com.nikichxp.food.ai.ImageService
import com.nikichxp.food.ai.ranking.RankingService
import com.nikichxp.food.provider.CateringProvider
import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.DeliveryRef
import com.nikichxp.food.provider.ProviderAccount
import com.nikichxp.food.provider.ProviderException
import com.nikichxp.food.user.EatenDay
import com.nikichxp.food.user.EatenDayRepository
import com.nikichxp.food.user.EatenMeal
import com.nikichxp.food.user.User
import com.nikichxp.food.user.UserService
import com.nikichxp.food.user.normalizeDishName
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.LocalDate

@Service
class DeliveryHistoryService(
    private val userService: UserService,
    private val eatenDaysRepo: EatenDayRepository,
    private val imageService: ImageService,
    private val rankingService: RankingService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    suspend fun dishesByName(user: User): Map<String, OrderedDish> = countDishes(eatenFromOwnOrders(user))

    suspend fun sync(user: User, account: ProviderAccount): HistorySync {
        val provider = userService.provider(user)
        val past = pastDeliveries(provider, user, account)
        val known = eatenFromOwnOrders(user).map { it.id }.toSet()
        val missing = past.filter { eatenDayId(user, it) !in known }.sortedByDescending { it.date }

        val attempts = readMenus(provider, account, missing.take(DAYS_PER_REQUEST))
        val days = attempts.mapNotNull { it.getOrNull() }
        val nothingToShow = days.isEmpty() && known.isEmpty()
        if (nothingToShow) attempts.forEach { it.getOrThrow() }
        days.forEach { saveEatenDay(user, it) }

        val worthAskingAgain = days.isNotEmpty() && missing.size > days.size
        return HistorySync(loaded = past.size - missing.size + days.size, total = past.size, more = worthAskingAgain)
    }

    private suspend fun pastDeliveries(provider: CateringProvider, user: User, account: ProviderAccount): List<DeliveryRef> =
        provider.deliveries(account, userService.orderIds(user)).filter { !it.date.isAfter(LocalDate.now()) }

    private suspend fun readMenus(provider: CateringProvider, account: ProviderAccount, deliveries: List<DeliveryRef>): List<Result<DayMenu>> =
        coroutineScope { deliveries.map { async { readMenu(provider, account, it) } }.awaitAll() }

    private suspend fun readMenu(provider: CateringProvider, account: ProviderAccount, delivery: DeliveryRef): Result<DayMenu> =
        try {
            Result.success(provider.dayMenu(account, delivery))
        } catch (e: ProviderException) {
            log.warn("Can't read past delivery {}: {}", delivery.deliveryId, e.message)
            Result.failure(e)
        }

    private suspend fun saveEatenDay(user: User, day: DayMenu) {
        val namesRu = rankingService.namesRu(user, day.delivery.date)
        imageService.register(day.slots.map { it.currentDish })
        val meals = day.slots.map { slot -> slot.currentDish.let { EatenMeal(slot.name, it.name, namesRu[it.id], it.imageUrl) } }
        eatenDaysRepo.save(EatenDay(eatenDayId(user, day.delivery), user.id, day.delivery.orderId, day.delivery.date, meals))
    }

    private suspend fun eatenFromOwnOrders(user: User): List<EatenDay> {
        val orderIds = userService.orderIds(user)
        return eatenDaysRepo.findByUserId(user.id).toList().filter { it.orderId in orderIds }
    }

    private fun eatenDayId(user: User, delivery: DeliveryRef) = "${user.id}:${delivery.deliveryId}"

    companion object {
        private const val DAYS_PER_REQUEST = 6

        fun countDishes(days: List<EatenDay>): Map<String, OrderedDish> {
            val latestFirst = days.sortedByDescending { it.date }
            val mealOrder = latestFirst.flatMap { day -> day.meals.map { it.slotName } }.distinct()
            return latestFirst.flatMap { day -> day.meals.map { day.date to it } }
                .groupBy { (_, meal) -> normalizeDishName(meal.dishName) }
                .mapValues { (_, deliveries) -> summarize(deliveries, mealOrder) }
        }

        private fun summarize(latestFirst: List<Pair<LocalDate, EatenMeal>>, mealOrder: List<String>): OrderedDish {
            val meals = latestFirst.map { (_, meal) -> meal }
            val timesByMeal = meals.groupingBy { it.slotName }.eachCount()
            return OrderedDish(
                name = meals.first().dishName,
                nameRu = meals.firstNotNullOfOrNull { it.nameRu },
                imageUrl = meals.firstNotNullOfOrNull { it.imageUrl },
                meals = mealOrder.filter { it in timesByMeal }.associateWith { timesByMeal.getValue(it) },
                lastDate = latestFirst.first().first,
            )
        }
    }
}
