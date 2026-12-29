package com.nikichxp.food

import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.provider.DeliveryRef
import com.nikichxp.food.provider.ProviderAccount
import com.nikichxp.food.provider.viking.VikingProvider
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.web.reactive.function.client.WebClient
import java.net.InetSocketAddress
import java.time.LocalDate

class VikingRatingTest {
    private val reviews = mutableListOf<String>()
    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
        createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            if (exchange.requestURI.path == "/company/customer/review") reviews += body
            val response = (if (exchange.requestURI.path.startsWith("/company/general/menus")) MENU else "{}").toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        start()
    }
    private val account = ProviderAccount("login", "password")
    private val provider = VikingProvider(
        AppProperties(viking = AppProperties.Viking(baseUrl = "http://localhost:${server.address.port}/")), WebClient.builder())

    @AfterEach
    fun stop() = server.stop(0)

    @Test
    fun `only meals without a live review are unrated`() = runBlocking<Unit> {
        val meals = provider.unratedMeals(account, listOf(DeliveryRef("o", "d", LocalDate.of(2026, 12, 24))))
        assertThat(meals.map { it.dish.name }).containsExactly("never rated", "rating deleted")
    }

    @Test
    fun `a like is sent as 1 and a dislike as 0`() = runBlocking<Unit> {
        provider.rate(account, 7, liked = true)
        provider.rate(account, 7, liked = false)
        assertThat(reviews).containsExactly(
            """{"reviewId":{"menuMealId":7},"score":1,"text":""}""", """{"reviewId":{"menuMealId":7},"score":0,"text":""}""")
    }

    companion object {
        private const val MENU = """{"deliveryMenuMeal":[
            {"menuMealId":1,"amount":1,"menuMealName":"never rated","review":null},
            {"menuMealId":2,"amount":1,"menuMealName":"liked","review":{"score":1,"deleted":false}},
            {"menuMealId":3,"amount":1,"menuMealName":"disliked","review":{"score":0,"deleted":false}},
            {"menuMealId":4,"amount":1,"menuMealName":"rating deleted","review":{"score":0,"deleted":true}},
            {"menuMealId":5,"amount":0,"menuMealName":"removed from the order","review":null}]}"""
    }
}
