package com.nikichxp.food.user

import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.repository.kotlin.CoroutineCrudRepository
import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt

@Document("users")
data class User(
    @Id val id: Long,
    val name: String? = null,
    val username: String? = null,
    val photoUrl: String? = null,
    val approved: Boolean = false,
    val createdAt: Instant = Instant.now(),
    val prefs: Preferences = Preferences(),
    val provider: String = "viking",
    val providerLogin: String? = null,
    val providerPasswordEnc: String? = null,
    val orderIds: List<String> = emptyList(),
    val imageModel: String? = null,
    val rankingModel: String? = null,
    val scoreWeights: ScoreWeights = ScoreWeights.DEFAULT,
)

data class Preferences(
    val likes: String = "",
    val dislikes: String = "",
    val notes: String = "",
    val targetKcal: Int? = null,
    val targetProtein: Int? = null,
    val wizardDone: Boolean = false,
    val updatedAt: Instant = Instant.EPOCH,
)

data class ScoreWeights(val ai: Int, val history: Int, val nutrition: Int) {
    init {
        require(minOf(ai, history, nutrition) >= 0 && ai + history + nutrition == 100) { "Score weights must be percentages adding up to 100: $this" }
    }

    fun withoutNutrition(): ScoreWeights {
        if (nutrition == 100) return DEFAULT.withoutNutrition()
        val aiShare = (100.0 * ai / (ai + history)).roundToInt()
        return ScoreWeights(aiShare, 100 - aiShare, 0)
    }

    companion object {
        val DEFAULT = ScoreWeights(ai = 60, history = 30, nutrition = 10)
    }
}

/** Caterer dish ids change between menus, so a dish is identified by its normalized name. */
@Document("ratings")
data class Rating(
    @Id val id: String,
    @Indexed val userId: Long,
    val dishName: String,
    val value: Int,
    val date: LocalDate,
    val at: Instant = Instant.now(),
) {
    companion object {
        fun id(userId: Long, dishName: String, date: LocalDate) = "$userId:${normalizeDishName(dishName)}:$date"
    }
}

@Document("choices")
data class Choice(
    @Id val id: String? = null,
    @Indexed val userId: Long,
    val date: String,
    val slotName: String,
    val dishName: String,
    val kcal: Int,
    val protein: Double,
    val at: Instant = Instant.now(),
)

@Document("favorites")
data class Favorite(@Id val id: String, @Indexed val userId: Long, val dishName: String, val at: Instant = Instant.now()) {
    companion object {
        fun id(userId: Long, dishName: String) = "$userId:${normalizeDishName(dishName)}"
    }
}

/** Past menus don't change and are slow to read from the caterer, so each day is saved once. */
@Document("eaten_days")
data class EatenDay(@Id val id: String, @Indexed val userId: Long, val orderId: String, val date: LocalDate, val meals: List<EatenMeal>)

data class EatenMeal(val slotName: String, val dishName: String, val nameRu: String?, val imageUrl: String?)

@Document("sessions")
data class Session(@Id val tokenHash: String, val userId: Long, @Indexed(expireAfter = "30d") val createdAt: Instant = Instant.now())

interface UserRepository : CoroutineCrudRepository<User, Long>
interface RatingRepository : CoroutineCrudRepository<Rating, String> {
    fun findByUserId(userId: Long): kotlinx.coroutines.flow.Flow<Rating>
}
interface ChoiceRepository : CoroutineCrudRepository<Choice, String> {
    fun findTop40ByUserIdOrderByAtDesc(userId: Long): kotlinx.coroutines.flow.Flow<Choice>
}
interface FavoriteRepository : CoroutineCrudRepository<Favorite, String> {
    fun findByUserId(userId: Long): kotlinx.coroutines.flow.Flow<Favorite>
}
interface EatenDayRepository : CoroutineCrudRepository<EatenDay, String> {
    fun findByUserId(userId: Long): kotlinx.coroutines.flow.Flow<EatenDay>
}
interface SessionRepository : CoroutineCrudRepository<Session, String>

fun normalizeDishName(name: String) = name.trim().lowercase().replace(Regex("\\s+"), " ")
