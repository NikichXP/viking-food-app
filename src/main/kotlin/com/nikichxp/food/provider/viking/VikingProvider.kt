package com.nikichxp.food.provider.viking

import com.fasterxml.jackson.databind.JsonNode
import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.provider.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.slf4j.LoggerFactory
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.BodyInserters
import org.springframework.web.reactive.function.client.WebClient
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/** kuchniavikinga.pl client panel (Dietly platform): cookie session from POST auth/login. */
@Component
class VikingProvider(private val props: AppProperties, builder: WebClient.Builder) : CateringProvider {

    override val id = "viking"

    override fun logout(login: String) {
        jars.remove(login)
    }

    private val log = LoggerFactory.getLogger(javaClass)
    private val cfg = props.viking
    private val http = builder.baseUrl(cfg.baseUrl).defaultHeader("company-id", cfg.companyId).build()
    private val jars = ConcurrentHashMap<String, MutableMap<String, String>>()
    private val cache = ConcurrentHashMap<String, Pair<Instant, Any>>()
    private val parallel = Semaphore(6)

    override suspend fun listOrders(account: ProviderAccount): List<OrderSummary> =
        get(account, "company/customer/order/all")
            .filter { it.path("status").asText() == "ACTIVE" }
            .map {
                OrderSummary(
                    id = it.path("orderId").asText(),
                    title = it.path("dietNames").joinToString { n -> n.asText() },
                    dateFrom = LocalDate.parse(it.path("dateFrom").asText()),
                    dateTo = LocalDate.parse(it.path("dateTo").asText()),
                )
            }

    override suspend fun deliveries(account: ProviderAccount, orderIds: List<String>): List<DeliveryRef> =
        orderIds.flatMap { orderId ->
            cached("order:$orderId", ORDER_TTL) { get(account, "company/customer/order/$orderId") }
                .path("deliveries")
                .filter { !it.path("deleted").asBoolean() }
                .map { DeliveryRef(orderId, it.path("deliveryId").asText(), LocalDate.parse(it.path("date").asText())) }
        }.sortedBy { it.date }

    override suspend fun dayMenu(account: ProviderAccount, delivery: DeliveryRef): DayMenu =
        cached("day:${delivery.deliveryId}", MENU_TTL) { loadDay(account, delivery) }

    override suspend fun choose(account: ProviderAccount, delivery: DeliveryRef, slotId: String, dishId: String) {
        request(account, HttpMethod.PUT,
            "company/customer/order/${delivery.orderId}/deliveries/${delivery.deliveryId}/delivery-meals/$slotId/switch?amount=1&dietCaloriesMealId=$dishId")
        cache.remove("day:${delivery.deliveryId}")
        cache.remove("order:${delivery.orderId}")
    }

    override suspend fun unratedMeals(account: ProviderAccount, deliveries: List<DeliveryRef>): List<DeliveredMeal> = coroutineScope {
        deliveries.map { delivery ->
            async {
                parallel.withPermit { deliveryMeals(account, delivery) }
                    .filter { it.path("menuMealId").isNumber && it.path("amount").asInt() > 0 && !isRated(it) }
                    .map { DeliveredMeal(it.path("menuMealId").asLong(), delivery.date, it.path("mealName").asText(), dish(it, it)) }
            }
        }.awaitAll().flatten().distinctBy { it.mealId }
    }

    private fun isRated(meal: JsonNode) = meal.path("review").let { it.path("score").isNumber && !it.path("deleted").asBoolean() }

    override suspend fun rate(account: ProviderAccount, mealId: Long, liked: Boolean) {
        val review = mapOf("reviewId" to mapOf("menuMealId" to mealId), "score" to if (liked) 1 else 0, "text" to "")
        request(account, HttpMethod.POST, "company/customer/review", review)
    }

    private suspend fun deliveryMeals(account: ProviderAccount, delivery: DeliveryRef): JsonNode =
        get(account, "company/general/menus/delivery/${delivery.deliveryId}/new").path("deliveryMenuMeal")

    private suspend fun loadDay(account: ProviderAccount, delivery: DeliveryRef): DayMenu = coroutineScope {
        val slots = deliveryMeals(account, delivery).map { meal ->
            async {
                val current = dish(meal, meal)
                val switchable = meal.path("switchable").asBoolean()
                val options = if (!switchable) emptyList() else try {
                    parallel.withPermit {
                        get(account, "company/customer/order/${delivery.orderId}/deliveries/${delivery.deliveryId}/delivery-meals/${meal.path("deliveryMealId").asText()}/switch")
                    }.path("mealChangeOptions").filter { it.path("canBeChanged").asBoolean(true) }
                        .map { dish(it.path("menuMealDetails"), it) }
                } catch (e: ProviderException) {
                    log.info("No switch options for delivery {}: {}", delivery.deliveryId, e.message)
                    emptyList()
                }
                MealSlot(
                    slotId = meal.path("deliveryMealId").asText(),
                    name = meal.path("mealName").asText(),
                    priority = meal.path("mealPriority").asInt(),
                    currentDishId = current.id,
                    changeable = options.size > 1,
                    options = listOf(current) + options.filter { it.id != current.id },
                )
            }
        }.awaitAll().sortedBy { it.priority }
        DayMenu(delivery, slots)
    }

    /** [details] has the dish fields, [wrapper] the option-level ones (diet variant, community score). */
    private fun dish(details: JsonNode, wrapper: JsonNode): Dish {
        val n = details.path("nutrition")
        return Dish(
            id = details.path("dietCaloriesMealId").asText(),
            name = details.path("menuMealName").asText().trim(),
            kcal = n.path("calories").asInt(),
            protein = n.path("protein").asDouble(),
            fat = n.path("fat").asDouble(),
            carbs = n.path("carbohydrate").asDouble(),
            weightG = n.path("weight").takeIf { it.isNumber }?.asInt(),
            ingredients = details.path("ingredients").map { it.path("name").asText().substringBefore(" (").lowercase() }.take(15),
            allergens = details.path("allergens").map { it.asText() }.filter { it.isNotBlank() },
            variant = (wrapper.path("dietOptionName").takeIf { it.isTextual } ?: details.path("dietName")).asText(null),
            communityScore = wrapper.path("reviewSummary").path("score").takeIf { it.isNumber }?.asDouble(),
            imageUrl = (wrapper.path("menuMealImageUrl").takeIf { it.isTextual } ?: details.path("image").takeIf { it.isTextual })?.asText(),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, ttl: Duration, load: suspend () -> T): T {
        cache[key]?.let { (at, value) -> if (at.plus(ttl).isAfter(Instant.now())) return value as T }
        return load().also { cache[key] = Instant.now() to it }
    }

    private suspend fun get(account: ProviderAccount, path: String): JsonNode = request(account, HttpMethod.GET, path)

    private suspend fun request(account: ProviderAccount, method: HttpMethod, path: String, json: Any? = null, retry: Boolean = true): JsonNode {
        val jar = jars[account.login] ?: login(account)
        val (status, body) = exchange(jar, method, path, json = json)
        if (status == HttpStatus.UNAUTHORIZED || status == HttpStatus.FORBIDDEN) {
            jars.remove(account.login)
            if (account.password == null) throw ProviderSessionExpired()
            if (retry) return request(account, method, path, json, retry = false)
        }
        if (!status.is2xxSuccessful) throw ProviderException("Viking $method $path -> ${status.value()} ${body.path("message").asText("")}")
        return body
    }

    /** Spring Security CSRF: echo the XSRF-TOKEN cookie as X-XSRF-TOKEN on unsafe methods (what axios does in the browser). */
    private suspend fun exchange(
        jar: MutableMap<String, String>, method: HttpMethod, path: String,
        form: org.springframework.util.MultiValueMap<String, String>? = null, json: Any? = null,
    ): Pair<org.springframework.http.HttpStatusCode, JsonNode> {
        val spec = http.method(method).uri(path).headers { h ->
            if (jar.isNotEmpty()) h["Cookie"] = jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
            jar["XSRF-TOKEN"]?.let { h["X-XSRF-TOKEN"] = it }
        }
        val withBody = when {
            form != null -> spec.contentType(MediaType.APPLICATION_FORM_URLENCODED).body(BodyInserters.fromFormData(form))
            json != null -> spec.contentType(MediaType.APPLICATION_JSON).bodyValue(json)
            else -> spec
        }
        return withBody.exchangeToMono { r ->
            r.headers().header("Set-Cookie").forEach { c ->
                val (name, value) = c.substringBefore(';').split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                if (value.isEmpty()) jar.remove(name) else jar[name] = value
            }
            r.bodyToMono(JsonNode::class.java).onErrorResume { reactor.core.publisher.Mono.empty() }
                .map { r.statusCode() to it }.defaultIfEmpty(r.statusCode() to MISSING)
        }.awaitSingle()
    }

    private suspend fun login(account: ProviderAccount): MutableMap<String, String> {
        val password = account.password ?: throw ProviderSessionExpired()
        val jar = ConcurrentHashMap<String, String>()
        exchange(jar, HttpMethod.GET, "open/feature-flags") // hands out the XSRF-TOKEN cookie
        val form = org.springframework.util.LinkedMultiValueMap<String, String>()
            .apply { add("username", account.login); add("password", password) }
        val (status, _) = exchange(jar, HttpMethod.POST, "auth/login", form)
        if (!status.is2xxSuccessful) throw ProviderException("Viking login failed: ${status.value()}")
        log.info("Logged in to Viking as {}***", account.login.take(3))
        return jar.also { jars[account.login] = it }
    }

    companion object {
        private val ORDER_TTL = Duration.ofMinutes(10)
        private val MENU_TTL = Duration.ofMinutes(30)
        private val MISSING: JsonNode = com.fasterxml.jackson.databind.node.MissingNode.getInstance()
    }
}
