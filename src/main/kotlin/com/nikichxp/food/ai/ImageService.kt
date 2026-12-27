package com.nikichxp.food.ai

import com.nikichxp.food.config.AppProperties
import com.nikichxp.food.provider.Dish
import com.nikichxp.food.user.normalizeDishName
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.slf4j.LoggerFactory
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.repository.kotlin.CoroutineCrudRepository
import org.springframework.stereotype.Service
import kotlinx.coroutines.future.await
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.async.AsyncRequestBody
import software.amazon.awssdk.core.async.AsyncResponseTransformer
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3AsyncClient
import software.amazon.awssdk.services.s3.model.NoSuchKeyException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** What to draw for a dish name ([id] = dish hash); pictures live in S3 under dishes/{id}-{model slug}, one per model. */
@Document("dish_images")
data class DishImage(@Id val id: String, val name: String, val ingredients: List<String>, val error: String? = null)

class StoredImage(val bytes: ByteArray, val mime: String)

interface DishImageRepository : CoroutineCrudRepository<DishImage, String>

private const val PROMPT_VERSION = 2
private val DRINK = Regex("smoothie|shake|koktajl", RegexOption.IGNORE_CASE)

@Service
class ImageService(
    private val openRouter: OpenRouterClient,
    private val props: AppProperties,
    private val images: DishImageRepository,
    private val models: AIModelService,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val bucket = props.s3.bucket
    private val s3 = S3AsyncClient.builder()
        .endpointOverride(URI(props.s3.endpoint))
        .region(Region.of(props.s3.region))
        .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(props.s3.accessKey, props.s3.secretKey)))
        .forcePathStyle(true)
        // B2 does not accept the SDK's default CRC32 checksum headers
        .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
        .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = ConcurrentHashMap<String, Deferred<StoredImage?>>()
    private val parallel = Semaphore(3)

    /** Bump [PROMPT_VERSION] when the prompt changes: new keys mean new pictures and new URLs past the browser cache. */
    private fun dishHash(dish: Dish): String = MessageDigest.getInstance("SHA-1")
        // the drink prompt only changes drink keys, so the other pictures stay cached
        .digest("$PROMPT_VERSION:${if (isDrink(dish.name)) "drink:" else ""}${normalizeDishName(dish.name)}".toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

    /** Image URL key: the dish hash plus the model, so switching models also changes the URL (browser cache). */
    fun imageKey(dish: Dish, model: AIModel) = "${dishHash(dish)}-${model.slug}"

    /** Remembers what to draw for a key, so the image endpoint can generate it lazily. */
    suspend fun register(dishes: Collection<Dish>) {
        val byKey = dishes.associateBy(::dishHash)
        val known = images.findAllById(byKey.keys).toList().map { it.id }.toSet()
        images.saveAll(byKey.filterKeys { it !in known }.map { (k, d) -> DishImage(k, d.name, d.ingredients) }).toList()
    }

    /** Generates on first request (shortcut: no budget cap, each new dish name costs one image call). */
    suspend fun get(key: String): StoredImage? {
        val model = models.bySlug(key.substringAfter('-'), AIPurpose.IMAGE) ?: return null
        val image = images.findById(key.substringBefore('-')) ?: return null
        // S3 is checked first: the bucket is shared, so a dish drawn once (by anyone, in any environment) is never paid for again
        fetch(key)?.let { return it }
        if (!openRouter.enabled) return null
        return inFlight.computeIfAbsent(key) { scope.async { parallel.withPermit { generate(image, model, key) }.also { inFlight.remove(key) } } }.await()
    }

    private fun objectKey(key: String) = "dishes/$key"

    private suspend fun fetch(key: String): StoredImage? = try {
        val obj = s3.getObject({ it.bucket(bucket).key(objectKey(key)) }, AsyncResponseTransformer.toBytes()).await()
        StoredImage(obj.asByteArray(), obj.response().contentType() ?: "image/png")
    } catch (e: Exception) {
        if (e is NoSuchKeyException || e.cause is NoSuchKeyException) null else throw e
    }

    private suspend fun generate(image: DishImage, model: AIModel, key: String): StoredImage? = try {
        val generated = openRouter.generateImage(model, prompt(image))
        s3.putObject({ it.bucket(bucket).key(objectKey(key)).contentType(generated.mime) }, AsyncRequestBody.fromBytes(generated.bytes)).await()
        log.info("Generated image for '{}' with {}", image.name, model.id)
        if (image.error != null) images.save(image.copy(error = null))
        StoredImage(generated.bytes, generated.mime)
    } catch (e: Exception) {
        log.warn("Image generation failed for '{}' with {}: {}", image.name, model.id, e.message)
        images.save(image.copy(error = e.message?.take(300)))
        null
    }

    private fun isDrink(name: String) = DRINK.containsMatchIn(name)

    private fun prompt(image: DishImage) = """
        Realistic, appetizing food photograph of ${
            if (isDrink(image.name)) "one drink poured into a clear glass bottle, standing on the table"
            else "one meal served on a plain white ceramic plate"
        },
        no plastic or takeaway containers, 45-degree angle, soft daylight, neutral background, no text, no labels, no hands.
        The dish (Polish name): "${image.name}".
        Main ingredients: ${image.ingredients.take(10).joinToString(", ")}.
    """.trimIndent()

}
