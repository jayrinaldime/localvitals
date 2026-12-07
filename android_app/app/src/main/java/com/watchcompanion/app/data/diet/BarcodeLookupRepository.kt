package com.watchcompanion.app.data.diet

import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.DietDao
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.remote.ReachabilityResult
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import java.io.IOException
import java.util.UUID
import retrofit2.HttpException

sealed interface BarcodeLookupResult {
    data class LocalHit(val foodItem: FoodItemEntity) : BarcodeLookupResult
    data class RemoteHit(val foodItem: FoodItemEntity) : BarcodeLookupResult
    data class NotFound(val barcode: String) : BarcodeLookupResult
    data class OffDisabled(val barcode: String) : BarcodeLookupResult
    data class OfflineMiss(val barcode: String) : BarcodeLookupResult
    data class NetworkError(val barcode: String, val message: String) : BarcodeLookupResult
}

/**
 * Tiered barcode resolution:
 * 1. Local Room `food_items` lookup by `(userId, barcode)` (instant offline hit, zero network).
 * 2. Home server `GET /api/v1/diet/barcode/{code}` (Open Food Facts proxy) with automatic
 *    caching into Room `food_items`.
 */
class BarcodeLookupRepository(
    private val dietDao: DietDao,
    private val endpointResolver: ServerEndpointResolver?,
    private val apiClientFactory: WatchApiClientFactory?,
    private val clock: Clock,
    private val uuidGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    @Suppress("ReturnCount")
    suspend fun lookup(userId: Long, userSlug: String?, barcode: String): BarcodeLookupResult {
        val cleanCode = barcode.trim()
        if (cleanCode.isEmpty()) {
            return BarcodeLookupResult.NotFound("")
        }

        // Tier 1: Local Room cache hit
        val local = dietDao.getFoodByBarcode(userId, cleanCode)
        if (local != null) {
            return BarcodeLookupResult.LocalHit(local)
        }

        // Tier 2: Home server Open Food Facts lookup
        val resolver = endpointResolver
        val factory = apiClientFactory
        if (resolver == null || factory == null) {
            return BarcodeLookupResult.OfflineMiss(cleanCode)
        }

        val baseUrl = when (val reachability = resolver.resolveEndpoint()) {
            is ReachabilityResult.LocalLan -> reachability.baseUrl
            is ReachabilityResult.RemoteVpn -> reachability.baseUrl
            else -> return BarcodeLookupResult.OfflineMiss(cleanCode)
        }

        return try {
            val dto = factory.createService(baseUrl).lookupBarcode(
                code = cleanCode,
                userId = userSlug
            )
            val entity = mapRemoteDtoToEntity(userId, cleanCode, dto)
            dietDao.upsertFoodItem(entity)
            BarcodeLookupResult.RemoteHit(entity)
        } catch (err: HttpException) {
            when (err.code()) {
                HTTP_NOT_FOUND -> BarcodeLookupResult.NotFound(cleanCode)
                HTTP_SERVICE_UNAVAILABLE -> BarcodeLookupResult.OffDisabled(cleanCode)
                else -> BarcodeLookupResult.NetworkError(cleanCode, "HTTP ${err.code()}")
            }
        } catch (err: IOException) {
            BarcodeLookupResult.NetworkError(cleanCode, err.message ?: "Network error")
        }
    }

    private fun mapRemoteDtoToEntity(
        userId: Long,
        cleanCode: String,
        dto: com.watchcompanion.app.data.remote.dto.FoodItemResponseDto
    ): FoodItemEntity {
        val now = clock.nowEpochSeconds()
        return FoodItemEntity(
            userId = userId,
            clientUuid = dto.clientUuid?.takeIf { it.isNotBlank() } ?: uuidGenerator(),
            name = dto.name.trim().ifEmpty { "Product $cleanCode" },
            brand = dto.brand.trim(),
            barcode = dto.barcode?.trim()?.takeIf { it.isNotEmpty() } ?: cleanCode,
            servingSizeLabel = dto.servingSizeLabel.trim().ifEmpty { "1 serving" },
            servingGrams = dto.servingGrams,
            kcal = dto.kcal.coerceAtLeast(0.0),
            proteinG = dto.proteinG,
            carbsG = dto.carbsG,
            fatG = dto.fatG,
            fiberG = dto.fiberG,
            sugarG = dto.sugarG,
            sodiumMg = dto.sodiumMg,
            alcoholKcal = dto.alcoholKcal,
            isFavorite = dto.isFavorite,
            source = dto.source.ifBlank { "open_food_facts" },
            createdUtc = dto.createdUtc ?: now,
            updatedUtc = dto.updatedUtc ?: now,
            syncState = SyncState.SYNCED
        )
    }

    private companion object {
        const val HTTP_NOT_FOUND = 404
        const val HTTP_SERVICE_UNAVAILABLE = 503
    }
}
