package com.nikichxp.food.favorites

import com.nikichxp.food.provider.DayMenu
import com.nikichxp.food.provider.Dish
import com.nikichxp.food.provider.MealSlot
import com.nikichxp.food.user.Favorite
import com.nikichxp.food.user.FavoriteRepository
import com.nikichxp.food.user.User
import com.nikichxp.food.user.normalizeDishName
import kotlinx.coroutines.flow.toList
import org.springframework.stereotype.Service

@Service
class FavoriteService(
    private val favoritesRepo: FavoriteRepository,
    private val deliveryHistory: DeliveryHistoryService,
) {
    suspend fun set(user: User, dishName: String, favorite: Boolean) {
        val id = Favorite.id(user.id, dishName)
        if (favorite) favoritesRepo.save(Favorite(id, user.id, dishName.trim())) else favoritesRepo.deleteById(id)
    }

    suspend fun ofDay(user: User, day: DayMenu): FavoritesOfDay {
        val names = favoritesByName(user).keys
        val ordered = deliveryHistory.dishesByName(user)
        return FavoritesOfDay(names, ordered, favoritePicks(day, names, ordered))
    }

    suspend fun orderedDishes(user: User): List<Pair<OrderedDish, Boolean>> {
        val favorites = favoritesByName(user)
        val ordered = deliveryHistory.dishesByName(user)
        val mostOrderedFirst = ordered.entries.sortedByDescending { it.value.total }.map { (name, dish) -> dish to (name in favorites) }
        val favoritesNeverDelivered = (favorites - ordered.keys).values.map { OrderedDish.neverDelivered(it.dishName) to true }
        return mostOrderedFirst + favoritesNeverDelivered
    }

    private suspend fun favoritesByName(user: User): Map<String, Favorite> =
        favoritesRepo.findByUserId(user.id).toList().associateBy { normalizeDishName(it.dishName) }

    companion object {
        fun favoritePicks(day: DayMenu, names: Set<String>, ordered: Map<String, OrderedDish>): Map<String, String> =
            day.slots.mapNotNull { slot -> favoriteToTake(slot, names, ordered)?.let { slot.slotId to it.id } }.toMap()

        private fun favoriteToTake(slot: MealSlot, names: Set<String>, ordered: Map<String, OrderedDish>): Dish? {
            val favorites = slot.options.filter { normalizeDishName(it.name) in names }
            val alreadyChosen = favorites.find { it.id == slot.currentDishId }
            val mostOrdered = favorites.maxByOrNull { ordered[normalizeDishName(it.name)]?.total ?: 0 }
            return alreadyChosen ?: mostOrdered
        }
    }
}
