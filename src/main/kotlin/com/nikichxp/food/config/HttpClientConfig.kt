package com.nikichxp.food.config

import io.netty.channel.ChannelOption
import io.netty.resolver.DefaultAddressResolverGroup
import org.springframework.boot.web.reactive.function.client.WebClientCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import reactor.netty.http.client.HttpClient
import reactor.netty.resources.ConnectionProvider
import java.time.Duration

@Configuration
class HttpClientConfig {
    /**
     * Pooled connections are dropped after a short idle time: after a network change (laptop sleep, Wi-Fi switch)
     * a stale pooled connection otherwise hangs every request until the OS TCP timeout.
     */
    @Bean
    fun webClientCustomizer() = WebClientCustomizer { builder ->
        val pool = ConnectionProvider.builder("outbound")
            .maxIdleTime(Duration.ofSeconds(20))
            .evictInBackground(Duration.ofSeconds(30))
            .build()
        val http = HttpClient.create(pool)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10_000)
            .responseTimeout(Duration.ofMinutes(3)) // image models can take ~2 min
            // OS resolver instead of Netty's own UDP DNS client, which on macOS kept timing out after sleep / network changes
            .resolver(DefaultAddressResolverGroup.INSTANCE)
        builder.clientConnector(ReactorClientHttpConnector(http))
    }
}
