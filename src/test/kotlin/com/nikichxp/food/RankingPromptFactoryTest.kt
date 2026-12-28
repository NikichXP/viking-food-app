package com.nikichxp.food

import com.nikichxp.food.ai.ranking.RankingPromptFactory
import com.nikichxp.food.ai.ranking.TasteHistoryService
import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.DeliveryRef
import com.nikichxp.food.provider.Dish
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.Choice
import com.nikichxp.food.user.ChoiceRepository
import com.nikichxp.food.user.RatingRepository
import com.nikichxp.food.user.User
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.LocalDate

class RankingPromptFactoryTest {
    private val user = User(id = 1)
    private val ratings = mock(RatingRepository::class.java).also { `when`(it.findByUserId(user.id)).thenReturn(emptyFlow()) }
    private val choices = mock(ChoiceRepository::class.java)

    private fun dish(id: String) = Dish(id, "dish-$id", 500, 30.0, 10.0, 50.0, null, listOf("ryż"), emptyList(), null, null, null)

    private fun choice(date: String, dishName: String) = Choice(userId = user.id, date = date, slotName = "Obiad", dishName = dishName, kcal = 500, protein = 30.0)

    @Test
    fun `the model is not told what is already chosen for the day it ranks`() = runBlocking<Unit> {
        `when`(choices.findTop40ByUserIdOrderByAtDesc(user.id))
            .thenReturn(flowOf(choice("2027-01-04", "chosen-for-this-day"), choice("2027-01-03", "chosen-for-another-day")))
        fun day(currentDishId: String) = DayMenu(DeliveryRef("o", "d", LocalDate.of(2027, 1, 4)),
            listOf(MealSlot("s", "Obiad", 0, currentDishId, changeable = true, options = listOf(dish("a"), dish("b")))))
        suspend fun prompt(day: DayMenu) = RankingPromptFactory()
            .messages(user, day, day.slots, TasteHistoryService(ratings, choices).before(user, day)).values.single().last().getValue("content")

        assertThat(prompt(day("a"))).contains("chosen-for-another-day").doesNotContain("chosen-for-this-day")
        assertThat(prompt(day("a"))).isEqualTo(prompt(day("b")))
    }
}
