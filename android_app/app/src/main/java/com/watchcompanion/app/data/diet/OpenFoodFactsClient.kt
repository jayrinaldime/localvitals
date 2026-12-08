package com.watchcompanion.app.data.diet

import com.watchcompanion.app.BuildConfig
import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.core.DefaultCoroutineDispatchers
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface OpenFoodFactsLookupResult {
    data class Found(
        val barcode: String,
        val name: String,
        val brand: String,
        val servingSizeLabel: String,
        val servingGrams: Double?,
        val kcal: Double,
        val proteinG: Double?,
        val carbsG: Double?,
        val fatG: Double?,
        val fiberG: Double?,
        val sugarG: Double?,
        val sodiumMg: Double?
    ) : OpenFoodFactsLookupResult

    data class NotFound(val barcode: String) : OpenFoodFactsLookupResult
    data class NetworkError(val barcode: String, val message: String) : OpenFoodFactsLookupResult
    data class HttpError(val barcode: String, val code: Int) : OpenFoodFactsLookupResult
}

interface OpenFoodFactsClient {
    suspend fun lookupProduct(barcode: String): OpenFoodFactsLookupResult
}

/**
 * Direct Open Food Facts v2 HTTP client for mobile barcode lookups.
 * Queries `GET {baseUrl}/api/v2/product/{code}.json` with a polite `User-Agent`
 * and 6-second connect/read timeouts.
 */
class HttpOpenFoodFactsClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String = defaultUserAgent(),
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val json: Json = defaultJson(),
    private val dispatchers: CoroutineDispatchers = DefaultCoroutineDispatchers()
) : OpenFoodFactsClient {

    @Suppress("ReturnCount")
    override suspend fun lookupProduct(barcode: String): OpenFoodFactsLookupResult {
        val cleanCode = barcode.trim()
        if (cleanCode.isEmpty()) {
            return OpenFoodFactsLookupResult.NotFound("")
        }

        val encodedCode = URLEncoder.encode(cleanCode, StandardCharsets.UTF_8.name())
        val url = "${baseUrl.trimEnd('/')}/api/v2/product/$encodedCode.json"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .get()
            .build()

        return withContext(dispatchers.io) {
            try {
                okHttpClient.newCall(request).execute().use { response ->
                    when {
                        response.code == HTTP_NOT_FOUND -> OpenFoodFactsLookupResult.NotFound(cleanCode)
                        !response.isSuccessful -> OpenFoodFactsLookupResult.HttpError(cleanCode, response.code)
                        else -> parseSuccessResponse(cleanCode, response.code, response.body.string())
                    }
                }
            } catch (err: IOException) {
                OpenFoodFactsLookupResult.NetworkError(cleanCode, err.message ?: "Network error")
            }
        }
    }

    private fun parseSuccessResponse(cleanCode: String, httpCode: Int, body: String): OpenFoodFactsLookupResult {
        if (body.isBlank()) {
            return OpenFoodFactsLookupResult.NotFound(cleanCode)
        }
        val payload = try {
            json.decodeFromString(OpenFoodFactsResponseDto.serializer(), body)
        } catch (_: SerializationException) {
            return OpenFoodFactsLookupResult.HttpError(cleanCode, httpCode)
        }

        val product = payload.product
        if (payload.status == 0 || product == null) {
            return OpenFoodFactsLookupResult.NotFound(cleanCode)
        }

        val nutriments = product.nutriments ?: JsonObject(emptyMap())
        val name = product.productName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(MAX_NAME_LEN)
            ?: "Product $cleanCode"

        val brand = product.brands
            ?.trim()
            ?.take(MAX_BRAND_LEN)
            .orEmpty()

        val servingSizeLabel = product.servingSize
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(MAX_SERVING_LEN)
            ?: DEFAULT_SERVING_LABEL

        val servingGrams = (product.servingQuantity as? JsonPrimitive)
            ?.doubleOrNull
            ?.takeIf { it.isFinite() && it > 0.0 }

        return OpenFoodFactsLookupResult.Found(
            barcode = cleanCode,
            name = name,
            brand = brand,
            servingSizeLabel = servingSizeLabel,
            servingGrams = servingGrams,
            kcal = extractKcal(nutriments),
            proteinG = nutriments.servingOr100g("proteins"),
            carbsG = nutriments.servingOr100g("carbohydrates"),
            fatG = nutriments.servingOr100g("fat"),
            fiberG = nutriments.servingOr100g("fiber"),
            sugarG = nutriments.servingOr100g("sugars"),
            sodiumMg = extractSodiumMg(nutriments)
        )
    }

    private fun extractKcal(nutriments: JsonObject): Double {
        val raw = nutriments.servingOr100g("energy-kcal")
            ?: nutriments.servingOr100g("energy-kj")?.div(KJ_PER_KCAL)
            ?: 0.0
        return raw.coerceAtLeast(0.0)
    }

    private fun extractSodiumMg(nutriments: JsonObject): Double? =
        nutriments.servingOr100g("sodium")?.times(MG_PER_GRAM)
            ?: nutriments.servingOr100g("salt")?.times(SODIUM_MG_PER_G_SALT)

    private fun JsonObject.servingOr100g(baseKey: String): Double? =
        numOrNull("${baseKey}_serving") ?: numOrNull("${baseKey}_100g")

    private fun JsonObject.numOrNull(key: String): Double? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        return prim.doubleOrNull?.takeIf { it.isFinite() && it >= 0.0 }
    }

    @Serializable
    private data class OpenFoodFactsResponseDto(val status: Int = 0, val product: OpenFoodFactsProductDto? = null)

    @Serializable
    private data class OpenFoodFactsProductDto(
        @SerialName("product_name") val productName: String? = null,
        val brands: String? = null,
        @SerialName("serving_size") val servingSize: String? = null,
        @SerialName("serving_quantity") val servingQuantity: JsonElement? = null,
        val nutriments: JsonObject? = null
    )

    companion object {
        const val DEFAULT_BASE_URL = "https://world.openfoodfacts.org"
        private const val HTTP_NOT_FOUND = 404
        private const val TIMEOUT_SECONDS = 6L
        private const val KJ_PER_KCAL = 4.184
        private const val MG_PER_GRAM = 1000.0
        private const val SODIUM_MG_PER_G_SALT = 393.4
        private const val MAX_NAME_LEN = 200
        private const val MAX_BRAND_LEN = 160
        private const val MAX_SERVING_LEN = 80
        private const val DEFAULT_SERVING_LABEL = "100g"

        fun defaultUserAgent(): String = "WatchCompanion/${BuildConfig.VERSION_NAME} (Android)"

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
