package com.nikichxp.food.user

import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.config.SecretBox
import com.nikichxp.food.provider.CateringProvider
import com.nikichxp.food.provider.ProviderAccount
import com.nikichxp.food.provider.ProviderException
import org.springframework.stereotype.Service

@Service
class UserService(
    private val props: AppProperties,
    private val users: UserRepository,
    private val secretBox: SecretBox,
    providers: List<CateringProvider>,
) {
    private val providers = providers.associateBy { it.id }

    fun isOwner(user: User) = user.id == (props.ownerTelegramId ?: 1)

    suspend fun upsertFromTelegram(id: Long, name: String?, username: String?, photoUrl: String?): User {
        val existing = users.findById(id)
        val user = (existing ?: User(id = id)).copy(name = name, username = username, photoUrl = photoUrl)
        return users.save(if (id == (props.ownerTelegramId ?: 1)) user.copy(approved = true) else user)
    }

    fun provider(user: User): CateringProvider =
        providers[user.provider] ?: throw ProviderException("Unknown caterer ${user.provider}")

    /** The owner's caterer account comes from env; friends store theirs (encrypted) in Mongo. */
    fun account(user: User): ProviderAccount? = when {
        isOwner(user) && props.viking.username.isNotBlank() -> ProviderAccount(props.viking.username, props.viking.password)
        user.providerLogin != null -> ProviderAccount(user.providerLogin, user.providerPasswordEnc?.let(secretBox::decrypt))
        else -> null
    }

    fun orderIds(user: User): List<String> =
        user.orderIds.ifEmpty { if (isOwner(user)) props.viking.orderIds.filter { it.isNotBlank() } else emptyList() }

    /** Without [remember] only the caterer session (in memory) is kept, and it dies with it. */
    suspend fun saveAccount(user: User, login: String, password: String, remember: Boolean): User =
        users.save(user.copy(providerLogin = login, providerPasswordEnc = if (remember) secretBox.encrypt(password) else null))

    suspend fun save(user: User): User = users.save(user)

    suspend fun reload(user: User): User = users.findById(user.id) ?: user
}
