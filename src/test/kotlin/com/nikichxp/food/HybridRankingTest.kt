package com.nikichxp.food

import com.nikichxp.food.ai.ranking.DishScore
import com.nikichxp.food.ai.ranking.HybridRanking
import com.nikichxp.food.ai.ranking.NutritionTarget
import com.nikichxp.food.ai.ranking.ScorePart
import com.nikichxp.food.ai.ranking.ScoreParts
import com.nikichxp.food.ai.ranking.TasteHistory
import com.nikichxp.food.ai.ranking.TasteHistoryService
import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.DeliveryRef
import com.nikichxp.food.provider.Dish
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.Choice
import com.nikichxp.food.user.ChoiceRepository
import com.nikichxp.food.user.Preferences
import com.nikichxp.food.user.Rating
import com.nikichxp.food.user.RatingRepository
import com.nikichxp.food.user.ScoreWeights
import com.nikichxp.food.user.User
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.LocalDate

class HybridRankingTest {
    private val date = LocalDate.of(2027, 1, 4)

    private fun dish(id: String, kcal: Int = 500, protein: Double = 30.0, communityScore: Double? = null) =
        Dish(id, "dish-$id", kcal, protein, 10.0, 50.0, null, emptyList(), emptyList(), null, communityScore, null)

    private fun slot(name: String, vararg dishes: Dish) =
        MealSlot("id-$name", name, 0, dishes.first().id, changeable = dishes.size > 1, options = dishes.toList())

    private fun ranking(
        vararg slots: MealSlot, ai: Map<String, Int>, prefs: Preferences = Preferences(), favorites: Map<String, String> = emptyMap(),
        history: TasteHistory = TasteHistory(), weights: ScoreWeights = ScoreWeights.DEFAULT,
    ) = HybridRanking(DayMenu(DeliveryRef("o", "d", date), slots.toList()), prefs, weights, ai.mapValues { DishScore(it.value) }, favorites, history)

    private fun rating(dishId: String, value: Int) = Rating("$dishId$value", 1, "Dish-$dishId", value, date.minusDays(3))

    private fun choice(dishId: String, on: LocalDate) =
        Choice(userId = 1, date = on.toString(), slotName = "Obiad", dishName = "dish-$dishId", kcal = 500, protein = 30.0)

    @Test
    fun `without targets nutrition is left out, an unknown dish has a neutral history and an AI score is capped`() {
        val score = ranking(slot("Obiad", dish("a"), dish("b")), ai = mapOf("a" to 70, "b" to 130)).dishes()
        assertThat(score.mapValues { it.value.score }).isEqualTo(mapOf("a" to 63, "b" to 84))
        assertThat(score.getValue("a").parts?.nutrition).isNull()
        assertThat(score.getValue("a").parts?.history).isEqualTo(ScorePart(50, weightPercent = 33))
    }

    @Test
    fun `a good sign raises and a bad one lowers the score however tasty the AI finds the dish`() {
        val signs = listOf("unknown", "liked", "disliked", "chosen", "popular")
        val options = signs.map { dish(it, communityScore = if (it == "popular") 85.0 else null) }.toTypedArray()
        val history = TasteHistory(listOf(rating("liked", 1), rating("disliked", -1)), listOf(choice("chosen", date.minusDays(1))))
        for (aiScore in listOf(10, 50, 90)) {
            val scores = ranking(slot("Obiad", *options), ai = signs.associateWith { aiScore }, history = history).dishes().mapValues { it.value.score }
            val unknown = scores.getValue("unknown")
            assertThat(listOf("liked", "chosen", "popular").map { scores.getValue(it) }).allMatch { it > unknown }
            assertThat(scores.getValue("disliked")).isLessThan(unknown)
        }
    }

    @Test
    fun `history skips the ranked day and keeps only the last choice for each meal`() = runBlocking<Unit> {
        val ratings = mock(RatingRepository::class.java).also { `when`(it.findByUserId(1)).thenReturn(emptyFlow()) }
        val choices = mock(ChoiceRepository::class.java).also {
            `when`(it.findTop40ByUserIdOrderByAtDesc(1)).thenReturn(
                flowOf(choice("today", date), choice("final", date.minusDays(1)), choice("changed-mind", date.minusDays(1))))
        }
        val history = TasteHistoryService(ratings, choices).before(User(id = 1), DayMenu(DeliveryRef("o", "d", date), emptyList()))
        assertThat(history.choicesLatestFirst.map { it.dishName }).containsExactly("dish-final")
    }

    @Test
    fun `by default the score is 60 percent taste, 30 percent history and 10 percent nutrition`() {
        val score = ranking(slot("Obiad", dish("a", kcal = 500)), ai = mapOf("a" to 80), prefs = Preferences(targetKcal = 1000)).dishes().getValue("a")
        assertThat(score.parts).isEqualTo(ScoreParts(ai = ScorePart(80, 60), history = ScorePart(50, 30), nutrition = ScorePart(50, 10)))
        assertThat(score.score).isEqualTo(68)
    }

    @Test
    fun `the user's weights decide both the score and the pick`() {
        fun ranking(weights: ScoreWeights) = ranking(slot("Obiad", dish("tasty", kcal = 200), dish("fitting", kcal = 1000)),
            ai = mapOf("tasty" to 100, "fitting" to 20), prefs = Preferences(targetKcal = 1000), weights = weights)
        assertThat(ranking(ScoreWeights(100, 0, 0)).picks()).isEqualTo(mapOf("id-Obiad" to "tasty"))
        assertThat(ranking(ScoreWeights(100, 0, 0)).dishes().mapValues { it.value.score }).isEqualTo(mapOf("tasty" to 100, "fitting" to 20))
        assertThat(ranking(ScoreWeights(0, 0, 100)).picks()).isEqualTo(mapOf("id-Obiad" to "fitting"))
        assertThat(ranking(ScoreWeights(0, 100, 0)).dishes().values.map { it.score }).containsOnly(50)
    }

    @Test
    fun `only nutrition chosen but no target falls back to the default taste weights`() {
        val score = ranking(slot("Obiad", dish("a")), ai = mapOf("a" to 80), weights = ScoreWeights(0, 0, 100)).dishes().getValue("a")
        assertThat(score.parts).isEqualTo(ScoreParts(ScorePart(80, 67), ScorePart(50, 33), null))
        assertThat(score.score).isEqualTo(70)
    }

    @Test
    fun `calories still matter when the order is far below the target`() {
        val scores = ranking(slot("Obiad", dish("small", kcal = 500), dish("big", kcal = 900)),
            ai = mapOf("small" to 80, "big" to 80), prefs = Preferences(targetKcal = 2000)).dishes()
        assertThat(scores.getValue("big").score).isGreaterThan(scores.getValue("small").score)
    }

    @Test
    fun `nutrition fit is exact at the target, only a protein shortage counts, no target means no opinion`() {
        assertThat(NutritionTarget(2000.0, 100.0).fit(2000.0, 150.0)).isEqualTo(100.0)
        assertThat(NutritionTarget(2000.0, null).fit(1500.0, 0.0)).isEqualTo(75.0)
        assertThat(NutritionTarget(null, 100.0).fit(0.0, 75.0)).isEqualTo(75.0)
        assertThat(NutritionTarget(2000.0, null).fit(8000.0, 0.0)).isEqualTo(25.0)
        assertThat(NutritionTarget(0.0, null).fit(500.0, 10.0)).isNull()
    }

    @Test
    fun `picks fit the day target when tastes are equal, but a much tastier dish wins`() {
        fun picks(bigLunchTaste: Int) = ranking(
            slot("Śniadanie", dish("fixed", kcal = 600)),
            slot("Obiad", dish("big", kcal = 1400), dish("small", kcal = 400)),
            ai = mapOf("big" to bigLunchTaste, "small" to 50), prefs = Preferences(targetKcal = 1000),
        ).picks()
        assertThat(picks(bigLunchTaste = 50)).isEqualTo(mapOf("id-Obiad" to "small"))
        assertThat(picks(bigLunchTaste = 100)).isEqualTo(mapOf("id-Obiad" to "big"))
    }

    @Test
    fun `a favorite counts towards the day total and meals the AI did not score get no pick`() {
        val day = arrayOf(
            slot("Obiad", dish("current", kcal = 300), dish("favorite", kcal = 1200)),
            slot("Kolacja", dish("light", kcal = 300), dish("heavy", kcal = 1200)),
            slot("Deser", dish("x", kcal = 100), dish("y", kcal = 100)),
        )
        val ai = mapOf("light" to 60, "heavy" to 60)
        val prefs = Preferences(targetKcal = 1600)
        assertThat(ranking(*day, ai = ai, prefs = prefs).picks()).isEqualTo(mapOf("id-Kolacja" to "heavy"))
        assertThat(ranking(*day, ai = ai, prefs = prefs, favorites = mapOf("id-Obiad" to "favorite")).picks()).isEqualTo(mapOf("id-Kolacja" to "light"))
    }
}
