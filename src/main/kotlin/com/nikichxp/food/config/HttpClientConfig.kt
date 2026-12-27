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
    private val osResolverSurvivingNetworkChanges = DefaultAddressResolverGroup.INSTANCE

    @Bean
    fun webClientCustomizer() = WebClientCustomizer { builder ->
        val poolDroppingConnectionsLeftStaleByNetworkChanges = ConnectionProvider.builder("outbound")
            .maxIdleTime(Duration.ofSeconds(20))
            .evictInBackground(Duration.ofSeconds(30))
            .build()
        val http = HttpClient.create(poolDroppingConnectionsLeftStaleByNetworkChanges)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10_000)
            .responseTimeout(SLOWEST_IMAGE_MODEL_RESPONSE)
            .resolver(osResolverSurvivingNetworkChanges)
        builder.clientConnector(ReactorClientHttpConnector(http))
    }

    companion object {
        private val SLOWEST_IMAGE_MODEL_RESPONSE = Duration.ofMinutes(3)
    }
}
