package com.nikichxp.food.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("app")
data class AppProperties(
    val ownerTelegramId: Long? = null,
    val devLogin: Boolean = false,
    val secretKey: String = "",
    val secureCookie: Boolean = false,
    /** Origins of the frontend when it is served from another host than the API. */
    val allowedOrigins: List<String> = emptyList(),
    val tgbot: Tgbot = Tgbot(),
    val openRouter: OpenRouter = OpenRouter(),
    val viking: Viking = Viking(),
    val s3: S3 = S3(),
) {
    data class S3(val endpoint: String = "", val region: String = "", val bucket: String = "", val accessKey: String = "", val secretKey: String = "")
    data class Tgbot(val url: String = "", val clientId: String = "", val clientSecret: String = "")
    data class OpenRouter(
        val apiKey: String = "",
        val baseUrl: String = "https://openrouter.ai/api/v1",
        val reasoningEffort: String = "medium",
    )
    data class Viking(
        val baseUrl: String = "",
        val companyId: String = "",
        val username: String = "",
        val password: String = "",
        val orderIds: List<String> = emptyList(),
    )
}
