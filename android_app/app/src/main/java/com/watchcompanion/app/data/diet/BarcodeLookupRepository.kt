package com.watchcompanion.app.data.diet

import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.DietDao
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.ReachabilityResult
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.data.remote.dto.FoodItemResponseDto
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
 * Priority-ordered (`1 > 2 > 3`) barcode resolution:
 * 1. Local Room `food_items` lookup by `(userId, barcode)` (instant offline hit, zero network).
 * 2. Per-profile Open Food Facts opt-out guard (`OffDisabled` if `false`).
 * 3. Home server `GET /api/v1/diet/barcode/{code}` (only when on Local LAN or VPN) in parallel
 *    with Direct Mobile Open Food Facts (`OpenFoodFactsClient`), always preferring Tier 2 on hit
 *    and caching Tier 3 hits with [SyncState.PENDING_PUSH].
 */
class BarcodeLookupRepository(
    private val dietDao: DietDao,
    private val endpointResolver: ServerEndpointResolver?,
    private val apiClientFactory: WatchApiClientFactory?,
    private val clock: Clock,
    private val preferencesRepository: PreferencesRepository? = null,
    private val openFoodFactsClient: OpenFoodFactsClient? = null,
    private val bleHandoffController: BleHandoffController? = null,
    private val isServerEligible: (suspend () -> Boolean)? = null,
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

        // Per-profile opt-out guard
        val offEnabled = preferencesRepository?.isOpenFoodFactsEnabled(userId) ?: true
        if (!offEnabled) {
            return BarcodeLookupResult.OffDisabled(cleanCode)
        }

        val serverEligible = checkServerEligibility()
        val offClient = openFoodFactsClient

        if (!serverEligible) {
            if (offClient == null) {
                return BarcodeLookupResult.OfflineMiss(cleanCode)
            }
            return resolveTier3Result(userId, cleanCode, offClient.lookupProduct(cleanCode))
        }

        return coroutineScope {
            val tier2Deferred = async { lookupOnServer(userId, userSlug, cleanCode) }
            val tier3Deferred = offClient?.let { async { it.lookupProduct(cleanCode) } }

            when (val serverOutcome = tier2Deferred.await()) {
                is ServerOutcome.Hit -> {
                    tier3Deferred?.cancel()
                    dietDao.upsertFoodItem(serverOutcome.entity)
                    BarcodeLookupResult.RemoteHit(serverOutcome.entity)
                }
                is ServerOutcome.MissOrError -> {
                    if (tier3Deferred != null) {
                        resolveTier3Result(userId, cleanCode, tier3Deferred.await())
                    } else {
                        serverOutcome.fallbackResult
                    }
                }
            }
        }
    }

    private suspend fun checkServerEligibility(): Boolean {
        if (endpointResolver == null || apiClientFactory == null) return false
        isServerEligible?.let { return it() }
        bleHandoffController?.let { controller ->
            val state = controller.handoffState.value
            return state is BleHandoffState.AtHome || state is BleHandoffState.AwayOnline
        }
        return true
    }

    @Suppress("ReturnCount")
    private suspend fun lookupOnServer(userId: Long, userSlug: String?, cleanCode: String): ServerOutcome {
        val resolver = endpointResolver ?: return ServerOutcome.MissOrError(
            BarcodeLookupResult.OfflineMiss(cleanCode)
        )
        val factory = apiClientFactory ?: return ServerOutcome.MissOrError(
            BarcodeLookupResult.OfflineMiss(cleanCode)
        )

        val baseUrl = when (val reachability = resolver.resolveEndpoint()) {
            is ReachabilityResult.LocalLan -> reachability.baseUrl
            is ReachabilityResult.RemoteVpn -> reachability.baseUrl
            else -> return ServerOutcome.MissOrError(BarcodeLookupResult.OfflineMiss(cleanCode))
        }

        return try {
            val dto = factory.createService(baseUrl).lookupBarcode(
                code = cleanCode,
                userId = userSlug
            )
            ServerOutcome.Hit(mapRemoteDtoToEntity(userId, cleanCode, dto))
        } catch (err: HttpException) {
            val fallback = when (err.code()) {
                HTTP_NOT_FOUND -> BarcodeLookupResult.NotFound(cleanCode)
                HTTP_SERVICE_UNAVAILABLE -> BarcodeLookupResult.OffDisabled(cleanCode)
                else -> BarcodeLookupResult.NetworkError(cleanCode, "HTTP ${err.code()}")
            }
            ServerOutcome.MissOrError(fallback)
        } catch (err: IOException) {
            ServerOutcome.MissOrError(
                BarcodeLookupResult.NetworkError(cleanCode, err.message ?: "Network error")
            )
        }
    }

    private suspend fun resolveTier3Result(
        userId: Long,
        cleanCode: String,
        result: OpenFoodFactsLookupResult
    ): BarcodeLookupResult = when (result) {
        is OpenFoodFactsLookupResult.Found -> {
            val entity = mapOffFoundToEntity(userId, result)
            dietDao.upsertFoodItem(entity)
            BarcodeLookupResult.RemoteHit(entity)
        }
        is OpenFoodFactsLookupResult.NotFound -> BarcodeLookupResult.NotFound(cleanCode)
        is OpenFoodFactsLookupResult.NetworkError ->
            BarcodeLookupResult.NetworkError(cleanCode, result.message)
        is OpenFoodFactsLookupResult.HttpError ->
            BarcodeLookupResult.NetworkError(cleanCode, "HTTP ${result.code}")
    }

    private fun mapRemoteDtoToEntity(userId: Long, cleanCode: String, dto: FoodItemResponseDto): FoodItemEntity {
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

    private fun mapOffFoundToEntity(userId: Long, found: OpenFoodFactsLookupResult.Found): FoodItemEntity {
        val now = clock.nowEpochSeconds()
        return FoodItemEntity(
            userId = userId,
            clientUuid = uuidGenerator(),
            name = found.name,
            brand = found.brand,
            barcode = found.barcode,
            servingSizeLabel = found.servingSizeLabel,
            servingGrams = found.servingGrams,
            kcal = found.kcal.coerceAtLeast(0.0),
            proteinG = found.proteinG,
            carbsG = found.carbsG,
            fatG = found.fatG,
            fiberG = found.fiberG,
            sugarG = found.sugarG,
            sodiumMg = found.sodiumMg,
            alcoholKcal = null,
            isFavorite = false,
            source = "open_food_facts",
            createdUtc = now,
            updatedUtc = now,
            syncState = SyncState.PENDING_PUSH
        )
    }

    private sealed interface ServerOutcome {
        data class Hit(val entity: FoodItemEntity) : ServerOutcome
        data class MissOrError(val fallbackResult: BarcodeLookupResult) : ServerOutcome
    }

    private companion object {
        const val HTTP_NOT_FOUND = 404
        const val HTTP_SERVICE_UNAVAILABLE = 503
    }
}
