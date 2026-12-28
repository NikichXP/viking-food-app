package com.nikichxp.food

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.nikichxp.food.ai.AIModel
import com.nikichxp.food.ai.AIModelRepository
import com.nikichxp.food.ai.AIModelService
import com.nikichxp.food.ai.AIPurpose
import com.nikichxp.food.ai.OpenRouterClient
import com.nikichxp.food.ai.ranking.RankingPromptFactory
import com.nikichxp.food.ai.ranking.RankingRepository
import com.nikichxp.food.ai.ranking.RankingService
import com.nikichxp.food.ai.ranking.StoredRanking
import com.nikichxp.food.ai.ranking.TasteHistoryService
import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.DeliveryRef
import com.nikichxp.food.provider.Dish
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.ChoiceRepository
import com.nikichxp.food.user.RatingRepository
import com.nikichxp.food.user.User
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

class RankingServiceTest {
    private val user = User(id = 1)
    private val mapper: ObjectMapper = jacksonObjectMapper()
    private val requests = AtomicInteger()
    private val stored = mutableMapOf<String, StoredRanking>()

    private fun slot(name: String) = MealSlot("id-$name", name, 0, "$name-a", changeable = true, options = listOf("a", "b").map {
        Dish("$name-$it", "$name $it", 500, 30.0, 10.0, 50.0, null, emptyList(), emptyList(), null, null, null)
    })

    private val day = DayMenu(DeliveryRef("o", "d", LocalDate.of(2027, 1, 4)), listOf(slot("Obiad"), slot("Kolacja")))

    private fun service(vararg answers: String): RankingService {
        val http = WebClient.builder().exchangeFunction {
            val content = answers[requests.getAndIncrement()]
            val body = mapper.writeValueAsString(mapOf("choices" to listOf(mapOf("message" to mapOf("content" to content)))))
            Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", MediaType.APPLICATION_JSON_VALUE).body(body).build())
        }
        val props = AppProperties(openRouter = AppProperties.OpenRouter(apiKey = "test"))
        val ratings = mock(RatingRepository::class.java).also { `when`(it.findByUserId(user.id)).thenReturn(emptyFlow()) }
        val choices = mock(ChoiceRepository::class.java).also { `when`(it.findTop40ByUserIdOrderByAtDesc(user.id)).thenReturn(emptyFlow()) }
        val models = mock(AIModelRepository::class.java)
            .also { `when`(it.findAll()).thenReturn(flowOf(AIModel("m", setOf(AIPurpose.RANKING), defaultFor = setOf(AIPurpose.RANKING)))) }
        return RankingService(OpenRouterClient(props, http), props, inMemoryRankings(), AIModelService(models),
            RankingPromptFactory(), TasteHistoryService(ratings, choices), mapper)
    }

    private fun inMemoryRankings() = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(RankingRepository::class.java)) { _, method, args ->
        when (method.name) {
            "findById" -> stored[args[0]]
            "save" -> (args[0] as StoredRanking).also { stored[it.id] = it }
            else -> error("unexpected ${method.name}")
        }
    } as RankingRepository

    private fun answer(slot: String) = """{"dishes":{"$slot-a":{"score":40},"$slot-b":{"score":80},"unknown":{"score":99}}}"""

    @Test
    fun `each meal is its own request and the answers are merged`() = runBlocking<Unit> {
        val ranking = service(answer("Obiad"), answer("Kolacja")).rank(user, day, emptyMap())
        assertThat(requests.get()).isEqualTo(2)
        assertThat(ranking.dishes.keys).containsExactlyInAnyOrder("Obiad-a", "Obiad-b", "Kolacja-a", "Kolacja-b")
        assertThat(ranking.picks).isEqualTo(mapOf("id-Obiad" to "Obiad-b", "id-Kolacja" to "Kolacja-b"))
        assertThat(ranking.unranked).isEmpty()
    }

    @Test
    fun `a failed meal keeps the others and only it is asked again`() = runBlocking<Unit> {
        val service = service(answer("Obiad"), "sorry", answer("Kolacja"))
        val partial = service.rank(user, day, emptyMap())
        assertThat(partial.unranked).containsExactly("Kolacja")
        assertThat(partial.picks.keys).containsExactly("id-Obiad")
        assertThat(service.cached(user, day, emptyMap())).isNull()

        val complete = service.rank(user, day, emptyMap())
        assertThat(requests.get()).isEqualTo(3)
        assertThat(complete.picks.keys).containsExactlyInAnyOrder("id-Obiad", "id-Kolacja")
        assertThat(service.cached(user, day, emptyMap())?.dishes).isEqualTo(complete.dishes)
    }

    @Test
    fun `a failed recalculation keeps the saved scores of that meal and asks it again`() = runBlocking<Unit> {
        val service = service(answer("Obiad"), answer("Kolacja"), answer("Obiad"), "sorry", answer("Kolacja"))
        val before = service.rank(user, day, emptyMap())
        val recalculated = service.rank(user, day, emptyMap(), force = true)
        assertThat(recalculated.unranked).containsExactly("Kolacja")
        assertThat(recalculated.dishes).isEqualTo(before.dishes)
        assertThat(recalculated.picks).isEqualTo(before.picks)

        service.rank(user, day, emptyMap())
        assertThat(requests.get()).isEqualTo(5)
        assertThat(service.cached(user, day, emptyMap())).isNotNull()
    }

    @Test
    fun `when every meal fails the error is reported and nothing is saved`() {
        assertThatThrownBy { runBlocking { service("sorry", "{}").rank(user, day, emptyMap()) } }.isInstanceOf(IllegalStateException::class.java)
        assertThat(stored).isEmpty()
    }
}
