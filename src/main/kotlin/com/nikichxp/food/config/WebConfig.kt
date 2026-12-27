package com.nikichxp.food.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.reactive.CorsWebFilter
import java.time.Duration

private const val BEFORE_SESSION_FILTER = Ordered.HIGHEST_PRECEDENCE

@Configuration
class WebConfig {
    @Bean
    @Order(BEFORE_SESSION_FILTER)
    fun corsFilter(props: AppProperties): CorsWebFilter {
        val cors = CorsConfiguration().apply {
            allowedOrigins = props.allowedOrigins
            allowedMethods = listOf("GET", "POST", "PUT")
            allowedHeaders = listOf("Content-Type")
            allowCredentials = true
            setMaxAge(Duration.ofDays(1))
        }
        return CorsWebFilter { cors }
    }
}
