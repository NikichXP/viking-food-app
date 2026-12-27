package com.nikichxp.food.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.reactive.CorsWebFilter
import java.time.Duration

@Configuration
class WebConfig {
    /** Runs before SessionFilter: preflights carry no cookie, and the browser must be able to read a 401. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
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
