package com.nikichxp.food

import com.nikichxp.food.ai.ImageService
import com.nikichxp.food.ai.ranking.RankingService
import com.nikichxp.food.favorites.DeliveryHistoryService
import com.nikichxp.food.favorites.HistorySync
import com.nikichxp.food.provider.CateringProvider
import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.DeliveryRef
import com.nikichxp.food.provider.Dish
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.provider.ProviderAccount
import com.nikichxp.food.provider.ProviderException
import com.nikichxp.food.user.EatenDay
import com.nikichxp.food.user.EatenDayRepository
import com.nikichxp.food.user.EatenMeal
import com.nikichxp.food.user.User
import com.nikichxp.food.user.UserService
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.stubbing.Answer
import java.time.LocalDate

class DeliveryHistoryServiceTest {
    private val user = User(id = 1)
    private val account = ProviderAccount("login", "password")
    private val saved = mutableListOf<EatenDay>()
    private val unreadable = mutableSetOf<String>()
    private val today = LocalDate.now()
    private val deliveries = (-1L..8L).map { daysAgo -> DeliveryRef("own", "$daysAgo", today.minusDays(daysAgo)) }

    private val eatenDays = mock(EatenDayRepository::class.java, Answer { call ->
        when (call.method.name) {
            "findByUserId" -> saved.toList().asFlow()
            "save" -> call.getArgument<EatenDay>(0).also { saved += it }
            else -> null
        }
    })
    private val provider = mock(CateringProvider::class.java, Answer { call ->
        when (call.method.name) {
            "deliveries" -> deliveries
            "dayMenu" -> call.getArgument<DeliveryRef>(1).let { if (it.deliveryId in unreadable) throw ProviderException("down") else menu(it) }
            else -> null
        }
    })
    private val users = mock(UserService::class.java, Answer { call ->
        when (call.method.name) { "provider" -> provider; "orderIds" -> listOf("own"); else -> null }
    })
    private val rankings = mock(RankingService::class.java, Answer { call -> if (call.method.name == "namesRu") mapOf("eaten" to "Суп") else null })
    private val service = DeliveryHistoryService(users, eatenDays, mock(ImageService::class.java), rankings)

    private fun dish(id: String) = Dish(id, "dish-$id", 500, 30.0, 10.0, 50.0, null, emptyList(), emptyList(), null, null, "$id.png")

    private fun menu(ref: DeliveryRef) = DayMenu(ref, listOf(MealSlot("s", "Obiad", 0, "eaten", true, listOf(dish("other"), dish("eaten")))))

    @Test
    fun `reads unread past days in batches, latest first, until nothing is left`() = runBlocking<Unit> {
        assertThat(service.sync(user, account)).isEqualTo(HistorySync(loaded = 6, total = 9, more = true))
        assertThat(saved.map { it.date }).containsExactlyElementsOf((0L..5L).map { today.minusDays(it) })
        assertThat(saved.first()).isEqualTo(EatenDay("1:0", 1, "own", today, listOf(EatenMeal("Obiad", "dish-eaten", "Суп", "eaten.png"))))

        assertThat(service.sync(user, account)).isEqualTo(HistorySync(loaded = 9, total = 9, more = false))
        assertThat(service.sync(user, account)).isEqualTo(HistorySync(loaded = 9, total = 9, more = false))
        assertThat(saved).hasSize(9)
    }

    @Test
    fun `an unreadable day is skipped and asked again next time`() = runBlocking<Unit> {
        unreadable += "2"
        assertThat(service.sync(user, account)).isEqualTo(HistorySync(loaded = 5, total = 9, more = true))
        unreadable.clear()
        assertThat(service.sync(user, account)).isEqualTo(HistorySync(loaded = 9, total = 9, more = false))
    }

    @Test
    fun `a batch that reads nothing stops the sync, and fails it when there is no history to show`() = runBlocking<Unit> {
        unreadable += deliveries.map { it.deliveryId }
        assertThrows<ProviderException> { service.sync(user, account) }
        saved += EatenDay("1:0", 1, "own", today, emptyList())
        assertThat(service.sync(user, account)).isEqualTo(HistorySync(loaded = 1, total = 9, more = false))
    }
}
