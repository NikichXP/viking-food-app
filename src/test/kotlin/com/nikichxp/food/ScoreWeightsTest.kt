package com.nikichxp.food

import com.nikichxp.food.ai.AIModelService
import com.nikichxp.food.ai.ImageService
import com.nikichxp.food.ai.IngredientTranslations
import com.nikichxp.food.ai.ranking.RankingService
import com.nikichxp.food.auth.USER_ATTR
import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.config.SecretBox
import com.nikichxp.food.favorites.DeliveryHistoryService
import com.nikichxp.food.favorites.FavoriteService
import com.nikichxp.food.menu.MenuController
import com.nikichxp.food.user.ChoiceRepository
import com.nikichxp.food.user.RatingRepository
import com.nikichxp.food.user.ScoreWeights
import com.nikichxp.food.user.User
import com.nikichxp.food.user.UserRepository
import com.nikichxp.food.user.UserService
import org.assertj.core.api.Assertions.assertThat
import org.bson.Document
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.data.mongodb.core.convert.MappingMongoConverter
import org.springframework.data.mongodb.core.convert.MongoCustomConversions
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver
import org.springframework.data.mongodb.core.mapping.MongoMappingContext
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.web.server.WebFilter
import java.lang.reflect.Proxy

class ScoreWeightsTest {
    private var stored = User(id = 1, name = "Someone")

    private val users = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(UserRepository::class.java)) { _, method, args ->
        if (method.name == "save") (args[0] as User).also { stored = it } else error("unexpected ${method.name}")
    } as UserRepository

    private val controller = MenuController(
        UserService(AppProperties(), users, mock(SecretBox::class.java), emptyList()),
        mock(RankingService::class.java), mock(ImageService::class.java), mock(AIModelService::class.java), mock(IngredientTranslations::class.java),
        mock(RatingRepository::class.java), mock(ChoiceRepository::class.java), mock(FavoriteService::class.java), mock(DeliveryHistoryService::class.java),
    )

    private val client = WebTestClient.bindToController(controller)
        .webFilter<WebTestClient.ControllerSpec>(WebFilter { exchange, chain -> chain.filter(exchange.apply { attributes[USER_ATTR] = stored }) })
        .build()

    private fun put(json: String) = client.put().uri("/api/me/score-weights").contentType(MediaType.APPLICATION_JSON).bodyValue(json).exchange()

    private fun assertServed(weights: ScoreWeights) {
        client.get().uri("/api/me/score-weights").exchange().expectStatus().isOk.expectBody(ScoreWeights::class.java).isEqualTo(weights)
    }

    @Test
    fun `weights are saved for the user and nothing else changes`() {
        assertServed(ScoreWeights.DEFAULT)
        put("""{"ai":20,"history":30,"nutrition":50}""").expectStatus().isOk
        assertServed(ScoreWeights(20, 30, 50))
        assertThat(stored.name).isEqualTo("Someone")
    }

    @Test
    fun `weights that do not add up to 100 are rejected and not saved`() {
        for (json in listOf(
            """{"ai":50,"history":30,"nutrition":10}""", """{"ai":120,"history":-30,"nutrition":10}""", """{"ai":60,"history":30}""", "{}",
        )) put(json).expectStatus().isBadRequest
        assertThat(stored.scoreWeights).isEqualTo(ScoreWeights.DEFAULT)
    }

    @Test
    fun `without nutrition the rest still adds up to 100 for any weights`() {
        for (ai in 0..100) for (history in 0..100 - ai) {
            val rest = ScoreWeights(ai, history, 100 - ai - history).withoutNutrition()
            assertThat(rest.ai + rest.history).isEqualTo(100)
        }
    }

    @Test
    fun `a user saved before the setting existed gets the default, a saved choice is read back`() {
        val conversions = MongoCustomConversions(emptyList<Any>())
        val context = MongoMappingContext().apply { setSimpleTypeHolder(conversions.simpleTypeHolder) }
        val converter = MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context).apply { setCustomConversions(conversions); afterPropertiesSet() }
        assertThat(converter.read(User::class.java, Document("_id", 1L)).scoreWeights).isEqualTo(ScoreWeights.DEFAULT)
        val document = Document().also { converter.write(User(id = 1, scoreWeights = ScoreWeights(5, 0, 95)), it) }
        assertThat(converter.read(User::class.java, document).scoreWeights).isEqualTo(ScoreWeights(5, 0, 95))
    }
}
