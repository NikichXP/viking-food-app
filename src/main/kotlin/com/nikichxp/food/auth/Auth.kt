package com.nikichxp.food.auth

import com.fasterxml.jackson.databind.JsonNode
import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.user.Session
import com.nikichxp.food.user.SessionRepository
import com.nikichxp.food.user.User
import com.nikichxp.food.user.UserRepository
import com.nikichxp.food.user.UserService
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.reactor.mono
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.*
import org.springframework.web.reactive.function.BodyInserters
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64

const val SESSION_COOKIE = "food_session"
const val USER_ATTR = "user"

fun ServerWebExchange.currentUser(): User = getAttribute<User>(USER_ATTR)
    ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED)

private fun sha256(value: String) =
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

/** Login via tg-bot's OAuth (docs: tg-bot/docs/oauth-integration.md), or a dev shortcut when APP_DEV_LOGIN=true. */
@RestController
@RequestMapping("/api/auth")
class AuthController(
    private val props: AppProperties,
    private val sessions: SessionRepository,
    private val userService: UserService,
    builder: WebClient.Builder,
) {
    private val http = builder.build()
    private val random = SecureRandom()

    data class AuthConfig(val tgbotUrl: String, val clientId: String, val devLogin: Boolean)
    data class TelegramLogin(val code: String, val redirectUri: String)

    @GetMapping("/config")
    fun config() = AuthConfig(props.tgbot.url.trimEnd('/'), props.tgbot.clientId, props.devLogin)

    @PostMapping("/telegram")
    suspend fun telegram(@RequestBody body: TelegramLogin, exchange: ServerWebExchange) {
        val response = http.post().uri("${props.tgbot.url.trimEnd('/')}/oauth/token")
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body(BodyInserters.fromFormData("grant_type", "authorization_code")
                .with("code", body.code).with("redirect_uri", body.redirectUri)
                .with("client_id", props.tgbot.clientId).with("client_secret", props.tgbot.clientSecret))
            .exchangeToMono { r -> r.bodyToMono(JsonNode::class.java).map { r.statusCode() to it } }
            .awaitSingle()
        if (!response.first.is2xxSuccessful) throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Telegram login rejected")
        val u = response.second.path("user")
        val user = userService.upsertFromTelegram(
            u.path("id").asLong(), u.path("name").asText(null), u.path("username").asText(null), u.path("photoUrl").asText(null))
        startSession(user, exchange)
    }

    @PostMapping("/dev")
    suspend fun dev(exchange: ServerWebExchange) {
        if (!props.devLogin) throw ResponseStatusException(HttpStatus.NOT_FOUND)
        startSession(userService.upsertFromTelegram(props.ownerTelegramId ?: 1, "Owner (dev)", null, null), exchange)
    }

    @PostMapping("/logout")
    suspend fun logout(exchange: ServerWebExchange) {
        exchange.request.cookies.getFirst(SESSION_COOKIE)?.let { sessions.deleteById(sha256(it.value)) }
        exchange.response.addCookie(cookie("", Duration.ZERO))
    }

    private suspend fun startSession(user: User, exchange: ServerWebExchange) {
        val token = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        sessions.save(Session(sha256(token), user.id))
        exchange.response.addCookie(cookie(token, Duration.ofDays(30)))
    }

    private fun cookie(value: String, maxAge: Duration) = ResponseCookie.from(SESSION_COOKIE, value)
        .httpOnly(true).secure(props.secureCookie).sameSite("Lax").path("/").maxAge(maxAge).build()
}

/** Every /api call except /api/auth needs a session; unapproved users only see /api/me. */
@Component
class SessionFilter(private val sessions: SessionRepository, private val users: UserRepository) : WebFilter {
    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> {
        val path = exchange.request.path.value()
        if (!path.startsWith("/api/") || path.startsWith("/api/auth/")) return chain.filter(exchange)
        return mono {
            val user = exchange.request.cookies.getFirst(SESSION_COOKIE)?.value
                ?.let { sessions.findById(sha256(it)) }
                ?.let { users.findById(it.userId) }
            when {
                user == null -> reject(exchange, HttpStatus.UNAUTHORIZED)
                !user.approved && path != "/api/me" -> reject(exchange, HttpStatus.FORBIDDEN)
                else -> {
                    exchange.attributes[USER_ATTR] = user
                    chain.filter(exchange)
                }
            }.awaitSingleOrNull()
        }.then()
    }

    private fun reject(exchange: ServerWebExchange, status: HttpStatus): Mono<Void> {
        exchange.response.statusCode = status
        return exchange.response.setComplete()
    }
}
