package com.nikichxp.food.user

import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.repository.kotlin.CoroutineCrudRepository
import java.time.Instant
import java.time.LocalDate

@Document("users")
data class User(
    @Id val id: Long,
    val name: String? = null,
    val username: String? = null,
    val photoUrl: String? = null,
    /** Flip to true in Mongo to let a friend in; the owner is always approved. */
    val approved: Boolean = false,
    val createdAt: Instant = Instant.now(),
    val prefs: Preferences = Preferences(),
    val provider: String = "viking",
    val providerLogin: String? = null,
    val providerPasswordEnc: String? = null,
    val orderIds: List<String> = emptyList(),
    /** Chosen ai_models ids; null means the current default. */
    val imageModel: String? = null,
    val rankingModel: String? = null,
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

/**
 * Thumbs up/down on a dish on one menu day: the full history is kept, one record per dish per day
 * (dish matched by normalized name, since caterer ids change between menus).
 */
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

/** What the user picked through the app (history for the ranking prompt). */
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

@Document("sessions")
data class Session(@Id val tokenHash: String, val userId: Long, @Indexed(expireAfter = "30d") val createdAt: Instant = Instant.now())

interface UserRepository : CoroutineCrudRepository<User, Long>
interface RatingRepository : CoroutineCrudRepository<Rating, String> {
    fun findByUserId(userId: Long): kotlinx.coroutines.flow.Flow<Rating>
}
interface ChoiceRepository : CoroutineCrudRepository<Choice, String> {
    fun findTop40ByUserIdOrderByAtDesc(userId: Long): kotlinx.coroutines.flow.Flow<Choice>
}
interface SessionRepository : CoroutineCrudRepository<Session, String>

fun normalizeDishName(name: String) = name.trim().lowercase().replace(Regex("\\s+"), " ")
