package com.nikichxp.food.ai.ranking

import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.user.ChoiceRepository
import com.nikichxp.food.user.RatingRepository
import com.nikichxp.food.user.User
import kotlinx.coroutines.flow.toList
import org.springframework.stereotype.Service

@Service
class TasteHistoryService(private val ratingsRepo: RatingRepository, private val choicesRepo: ChoiceRepository) {
    suspend fun before(user: User, day: DayMenu): TasteHistory {
        val finalChoicesForOtherDays = choicesRepo.findTop40ByUserIdOrderByAtDesc(user.id).toList()
            .filter { it.date != day.delivery.date.toString() }
            .distinctBy { it.date to it.slotName }
        return TasteHistory(ratingsRepo.findByUserId(user.id).toList(), finalChoicesForOtherDays)
    }
}