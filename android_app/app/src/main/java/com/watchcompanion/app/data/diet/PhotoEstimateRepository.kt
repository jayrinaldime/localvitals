package com.watchcompanion.app.data.diet

import com.watchcompanion.app.data.remote.ReachabilityResult
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.data.remote.dto.EstimatePhotoRequestDto
import com.watchcompanion.app.data.remote.dto.EstimatedNutritionResponseDto
import java.io.IOException
import retrofit2.HttpException

sealed interface PhotoEstimateResult {
    data class Success(val estimate: EstimatedNutritionResponseDto) : PhotoEstimateResult
    data object NotConfigured : PhotoEstimateResult
    data class Offline(val reason: String = "") : PhotoEstimateResult
    data class ProviderUnavailable(val message: String) : PhotoEstimateResult
}

/**
 * Tier 2 Vision AI meal/product photo estimator talking to `POST /api/v1/diet/estimate-photo`.
 */
class PhotoEstimateRepository(
    private val endpointResolver: ServerEndpointResolver?,
    private val apiClientFactory: WatchApiClientFactory?
) {
    @Suppress("ReturnCount")
    suspend fun estimatePhoto(imageBase64: String, hint: String, userSlug: String?): PhotoEstimateResult {
        val resolver = endpointResolver
        val factory = apiClientFactory
        if (resolver == null || factory == null) {
            return PhotoEstimateResult.NotConfigured
        }

        val baseUrl = when (val reachability = resolver.resolveEndpoint()) {
            is ReachabilityResult.LocalLan -> reachability.baseUrl
            is ReachabilityResult.RemoteVpn -> reachability.baseUrl
            is ReachabilityResult.NotConfigured -> return PhotoEstimateResult.NotConfigured
            else -> return PhotoEstimateResult.Offline()
        }

        return try {
            val response = factory.createService(baseUrl).estimateMealPhoto(
                request = EstimatePhotoRequestDto(
                    imageBase64 = imageBase64,
                    hint = hint
                ),
                userId = userSlug
            )
            PhotoEstimateResult.Success(response)
        } catch (err: HttpException) {
            PhotoEstimateResult.ProviderUnavailable("HTTP ${err.code()}")
        } catch (err: IOException) {
            PhotoEstimateResult.Offline(err.message ?: "Offline")
        }
    }
}
