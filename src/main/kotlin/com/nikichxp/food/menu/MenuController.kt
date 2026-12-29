package com.nikichxp.food.menu

import com.nikichxp.food.ai.AIModelService
import com.nikichxp.food.ai.AIPurpose
import com.nikichxp.food.ai.ImageService
import com.nikichxp.food.ai.IngredientTranslations
import com.nikichxp.food.ai.ranking.Ranking
import com.nikichxp.food.ai.ranking.RankingService
import com.nikichxp.food.auth.currentUser
import com.nikichxp.food.favorites.DeliveryHistoryService
import com.nikichxp.food.favorites.FavoriteService
import com.nikichxp.food.favorites.FavoritesOfDay
import com.nikichxp.food.provider.*
import com.nikichxp.food.user.*
import kotlinx.coroutines.flow.toList
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.server.ServerWebExchange
import java.time.Instant
import java.time.LocalDate

@RestController
@RequestMapping("/api")
class MenuController(
    private val userService: UserService,
    private val rankingService: RankingService,
    private val imageService: ImageService,
    private val aiModels: AIModelService,
    private val translations: IngredientTranslations,
    private val ratings: RatingRepository,
    private val choices: ChoiceRepository,
    private val favorites: FavoriteService,
    private val deliveryHistory: DeliveryHistoryService,
) {
    data class MeView(
        val id: Long, val name: String?, val username: String?, val photoUrl: String?, val approved: Boolean,
        val owner: Boolean, val prefs: Preferences, val hasProviderAccount: Boolean, val providerLogin: String?, val orderIds: List<String>,
        val providerPasswordSaved: Boolean,
    )
    data class ProviderLogin(val login: String, val password: String, val remember: Boolean = false)
    data class OrderSelection(val orderIds: List<String>)
    data class DishView(
        val dish: Dish, val imageKey: String, val myRating: Int, val history: List<RatingMark>,
        val favorite: Boolean, val nameRu: String?, val eaten: Map<String, Int>,
    )
    data class RatingMark(val value: Int, val date: LocalDate)
    data class SlotView(val slotId: String, val name: String, val changeable: Boolean, val currentDishId: String, val options: List<DishView>,
        val favoriteDishId: String?)
    data class DayView(
        val date: LocalDate, val orderId: String, val deliveryId: String, val past: Boolean, val slots: List<SlotView>, val ranking: Ranking?,
        val ingredientsRu: Map<String, String>,
    )
    data class ChooseRequest(val slotId: String, val dishId: String)
    data class RateRequest(val dishName: String, val value: Int, val date: LocalDate, val mealId: Long? = null)
    data class UnratedMealView(val mealId: Long, val date: LocalDate, val slotName: String, val name: String, val imageKey: String, val imageUrl: String?)
    data class FavoriteRequest(val dishName: String, val favorite: Boolean)
    data class OrderedDishView(
        val name: String, val nameRu: String?, val imageKey: String, val imageUrl: String?, val total: Int,
        val meals: Map<String, Int>, val lastDate: LocalDate?, val favorite: Boolean,
    )
    data class OrderedDishesView(val dishes: List<OrderedDishView>, val daysLoaded: Int, val daysTotal: Int, val more: Boolean)
    data class ModelOption(val id: String, val note: String?, val isDefault: Boolean)
    data class ModelChoice(val options: List<ModelOption>, val selected: String)
    data class ModelsView(val image: ModelChoice, val ranking: ModelChoice)
    data class ModelSelection(val imageModel: String, val rankingModel: String)

    @GetMapping("/me")
    fun me(exchange: ServerWebExchange): MeView = exchange.currentUser().let { u ->
        MeView(u.id, u.name, u.username, u.photoUrl, u.approved, userService.isOwner(u), u.prefs,
            userService.account(u) != null, if (userService.isOwner(u)) null else u.providerLogin, userService.orderIds(u),
            userService.isOwner(u) || u.providerPasswordEnc != null)
    }

    @PutMapping("/me/preferences")
    suspend fun preferences(@RequestBody prefs: Preferences, exchange: ServerWebExchange): MeView {
        userService.save(exchange.currentUser().copy(prefs = prefs.copy(updatedAt = Instant.now())))
        return reloaded(exchange)
    }

    @PutMapping("/me/provider")
    suspend fun provider(@RequestBody body: ProviderLogin, exchange: ServerWebExchange): List<OrderSummary> {
        val user = exchange.currentUser()
        val provider = userService.provider(user).apply { logout(body.login.trim()) }
        val orders = try {
            provider.listOrders(ProviderAccount(body.login.trim(), body.password))
        } catch (e: ProviderException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Не удалось войти в кейтеринг: ${e.message}")
        }
        userService.saveAccount(user, body.login.trim(), body.password, body.remember)
        return orders
    }

    @GetMapping("/me/models")
    suspend fun models(exchange: ServerWebExchange): ModelsView {
        val user = exchange.currentUser()
        suspend fun choice(purpose: AIPurpose) = ModelChoice(
            aiModels.available(purpose).map { ModelOption(it.id, it.note, purpose in it.defaultFor) },
            aiModels.forUser(user, purpose).id,
        )
        return ModelsView(choice(AIPurpose.IMAGE), choice(AIPurpose.RANKING))
    }

    @PutMapping("/me/models")
    suspend fun selectModels(@RequestBody body: ModelSelection, exchange: ServerWebExchange): ModelsView {
        val enabled = aiModels.enabled()
        fun check(id: String, purpose: AIPurpose) = id.also {
            if (enabled.none { m -> m.id == id && purpose in m.purposes }) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Неизвестная модель: $id")
        }
        userService.save(exchange.currentUser().copy(imageModel = check(body.imageModel, AIPurpose.IMAGE), rankingModel = check(body.rankingModel, AIPurpose.RANKING)))
        reloaded(exchange)
        return models(exchange)
    }

    @GetMapping("/me/score-weights")
    fun scoreWeights(exchange: ServerWebExchange): ScoreWeights = exchange.currentUser().scoreWeights

    @PutMapping("/me/score-weights")
    suspend fun saveScoreWeights(@RequestBody weights: ScoreWeights, exchange: ServerWebExchange): ScoreWeights =
        userService.save(exchange.currentUser().copy(scoreWeights = weights)).scoreWeights

    @GetMapping("/orders")
    suspend fun orders(exchange: ServerWebExchange): List<OrderSummary> = exchange.currentUser().let { u ->
        userService.provider(u).listOrders(account(u))
    }

    @PutMapping("/me/orders")
    suspend fun selectOrders(@RequestBody body: OrderSelection, exchange: ServerWebExchange): MeView {
        userService.save(exchange.currentUser().copy(orderIds = body.orderIds))
        return reloaded(exchange)
    }

    @GetMapping("/deliveries")
    suspend fun deliveries(exchange: ServerWebExchange): List<DeliveryRef> = exchange.currentUser().let { u ->
        userService.provider(u).deliveries(account(u), userService.orderIds(u))
    }

    @GetMapping("/deliveries/{deliveryId}")
    suspend fun day(@PathVariable deliveryId: String, exchange: ServerWebExchange): DayView {
        val user = exchange.currentUser()
        return view(user, dayMenu(user, deliveryId))
    }

    @PostMapping("/deliveries/{deliveryId}/ranking")
    suspend fun rank(@PathVariable deliveryId: String, @RequestParam(defaultValue = "false") force: Boolean,
                     @RequestParam(required = false) ask: String?, exchange: ServerWebExchange): Ranking {
        val user = exchange.currentUser()
        return try {
            val day = dayMenu(user, deliveryId)
            rankingService.rank(user, day, favorites.ofDay(user, day).picks, force, ask)
        } catch (e: IllegalStateException) {
            throw ResponseStatusException(HttpStatus.BAD_GATEWAY, e.message)
        }
    }

    @PostMapping("/deliveries/{deliveryId}/choose")
    suspend fun choose(@PathVariable deliveryId: String, @RequestBody body: ChooseRequest, exchange: ServerWebExchange): DayView {
        val user = exchange.currentUser()
        val day = dayMenu(user, deliveryId)
        val slot = day.slots.find { it.slotId == body.slotId } ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "slot")
        val dish = slot.options.find { it.id == body.dishId } ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "dish")
        try {
            userService.provider(user).choose(account(user), day.delivery, slot.slotId, dish.id)
        } catch (e: ProviderException) {
            throw ResponseStatusException(HttpStatus.BAD_GATEWAY, "Кейтеринг не принял замену: ${e.message}")
        }
        choices.save(Choice(userId = user.id, date = day.delivery.date.toString(), slotName = slot.name, dishName = dish.name, kcal = dish.kcal, protein = dish.protein))
        return view(user, dayMenu(user, deliveryId))
    }

    @GetMapping("/unrated")
    suspend fun unrated(exchange: ServerWebExchange): List<UnratedMealView> {
        val user = exchange.currentUser()
        val provider = userService.provider(user)
        val meals = try {
            val delivered = provider.deliveries(account(user), userService.orderIds(user)).filter { !it.date.isAfter(LocalDate.now()) }
            provider.unratedMeals(account(user), delivered.sortedByDescending { it.date })
        } catch (e: ProviderException) {
            throw ResponseStatusException(HttpStatus.BAD_GATEWAY, e.message)
        }
        imageService.register(meals.map { it.dish })
        val imageModel = aiModels.forUser(user, AIPurpose.IMAGE)
        return meals.map { UnratedMealView(it.mealId, it.date, it.slotName, it.dish.name, imageService.imageKey(it.dish.name, imageModel), it.dish.imageUrl) }
    }

    @PutMapping("/ratings")
    suspend fun rate(@RequestBody body: RateRequest, exchange: ServerWebExchange) {
        val user = exchange.currentUser()
        if (body.date.isAfter(LocalDate.now())) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Оценить можно после доставки")
        if (body.mealId != null && body.value != 0) try {
            userService.provider(user).rate(account(user), body.mealId, liked = body.value > 0)
        } catch (e: ProviderException) {
            throw ResponseStatusException(HttpStatus.BAD_GATEWAY, "Кейтеринг не принял оценку: ${e.message}")
        }
        val id = Rating.id(user.id, body.dishName, body.date)
        if (body.value == 0) ratings.deleteById(id)
        else ratings.save(Rating(id, user.id, body.dishName.trim(), body.value.coerceIn(-1, 1), body.date))
    }

    @GetMapping("/dishes")
    suspend fun orderedDishes(exchange: ServerWebExchange): OrderedDishesView {
        val user = exchange.currentUser()
        val sync = try {
            deliveryHistory.sync(user, account(user))
        } catch (e: ProviderException) {
            throw ResponseStatusException(HttpStatus.BAD_GATEWAY, e.message)
        }
        val imageModel = aiModels.forUser(user, AIPurpose.IMAGE)
        val dishes = favorites.orderedDishes(user).map { (d, favorite) ->
            OrderedDishView(d.name, d.nameRu, imageService.imageKey(d.name, imageModel), d.imageUrl, d.total, d.meals, d.lastDate, favorite)
        }
        return OrderedDishesView(dishes, sync.loaded, sync.total, sync.more)
    }

    @PutMapping("/favorites")
    suspend fun favorite(@RequestBody body: FavoriteRequest, exchange: ServerWebExchange) =
        favorites.set(exchange.currentUser(), body.dishName, body.favorite)

    @GetMapping("/images/{key}")
    suspend fun image(@PathVariable key: String): ResponseEntity<ByteArray> {
        val image = imageService.getOrGenerate(key) ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.mime))
            .header("Cache-Control", "private, max-age=31536000, immutable").body(image.bytes)
    }

    private suspend fun reloaded(exchange: ServerWebExchange): MeView {
        val fresh = userService.reload(exchange.currentUser())
        exchange.attributes["user"] = fresh
        return me(exchange)
    }

    @ExceptionHandler(ProviderSessionExpired::class)
    fun sessionExpired(e: ProviderSessionExpired): ResponseEntity<Map<String, String?>> =
        ResponseEntity.status(HttpStatus.CONFLICT).body(mapOf("message" to e.message))

    private fun account(user: User) = userService.account(user)
        ?: throw ResponseStatusException(HttpStatus.CONFLICT, "Сначала подключи аккаунт кейтеринга")

    private suspend fun dayMenu(user: User, deliveryId: String): DayMenu {
        val provider = userService.provider(user)
        val ref = provider.deliveries(account(user), userService.orderIds(user)).find { it.deliveryId == deliveryId }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Нет такой доставки")
        return try {
            provider.dayMenu(account(user), ref)
        } catch (e: ProviderException) {
            throw ResponseStatusException(HttpStatus.BAD_GATEWAY, e.message)
        }
    }

    private suspend fun view(user: User, day: DayMenu): DayView {
        val favs: FavoritesOfDay = favorites.ofDay(user, day)
        val ranking = rankingService.cached(user, day, favs.picks)
        val myRatings = ratings.findByUserId(user.id).toList().groupBy { normalizeDishName(it.dishName) }
        imageService.register(day.slots.flatMap { it.options })
        val imageModel = aiModels.forUser(user, AIPurpose.IMAGE)
        return DayView(
            date = day.delivery.date, orderId = day.delivery.orderId, deliveryId = day.delivery.deliveryId,
            past = day.delivery.date.isBefore(LocalDate.now()),
            slots = day.slots.map { s ->
                SlotView(s.slotId, s.name, s.changeable, s.currentDishId,
                    s.options.map { d ->
                        val (today, other) = myRatings[normalizeDishName(d.name)].orEmpty().partition { it.date == day.delivery.date }
                        val ordered = favs.ordered[normalizeDishName(d.name)]
                        DishView(d, imageService.imageKey(d.name, imageModel), today.firstOrNull()?.value ?: 0,
                            other.sortedBy { it.date }.map { RatingMark(it.value, it.date) },
                            normalizeDishName(d.name) in favs.names, ordered?.nameRu, ordered?.meals.orEmpty())
                    }, favs.picks[s.slotId])
            },
            ranking = ranking,
            ingredientsRu = translations.translate(day.slots.flatMap { s -> s.options.flatMap { it.ingredients } }),
        )
    }
}
