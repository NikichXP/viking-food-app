package com.nikichxp.food.ai.ranking

import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document
import java.time.Instant

@Document("rankings")
data class StoredRanking(
    @Id val id: String, val inputHash: String, val model: String, val ranking: Ranking, val at: Instant = Instant.now(),
    val slots: Set<String>? = null,
)