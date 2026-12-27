package com.nikichxp.food.ai.ranking

import org.springframework.data.repository.kotlin.CoroutineCrudRepository

interface RankingRepository : CoroutineCrudRepository<StoredRanking, String>