package com.watchcompanion.app.data.remote

import com.watchcompanion.app.BuildConfig
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.remote.dto.AssignDeviceRequestDto
import com.watchcompanion.app.data.remote.dto.AssignedDeviceSummaryDto
import com.watchcompanion.app.data.remote.dto.DeviceAuthKeyResponseDto
import com.watchcompanion.app.data.remote.dto.DeviceAuthKeyUpdateRequestDto
import com.watchcompanion.app.data.remote.dto.DeviceAuthKeyUpdateResponseDto
import com.watchcompanion.app.data.remote.dto.EstimatePhotoRequestDto
import com.watchcompanion.app.data.remote.dto.EstimateTextRequestDto
import com.watchcompanion.app.data.remote.dto.EstimatedNutritionResponseDto
import com.watchcompanion.app.data.remote.dto.FoodItemResponseDto
import com.watchcompanion.app.data.remote.dto.MobileSyncPullResponseDto
import com.watchcompanion.app.data.remote.dto.MobileSyncPushRequestDto
import com.watchcompanion.app.data.remote.dto.MobileSyncPushResponseDto
import com.watchcompanion.app.data.remote.dto.ScaleListResponseDto
import com.watchcompanion.app.data.remote.dto.ScaleSyncNowResponseDto
import com.watchcompanion.app.data.remote.dto.UserCreateRequestDto
import com.watchcompanion.app.data.remote.dto.UserProfileDto
import com.watchcompanion.app.data.remote.dto.VersionResponseDto
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response as RetrofitResponse
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface WatchApiService {
    @GET("api/v1/version")
    suspend fun getVersion(): VersionResponseDto

    @GET("api/v1/users")
    suspend fun getUsers(): List<UserProfileDto>

    @POST("api/v1/users")
    suspend fun createUser(@Body request: UserCreateRequestDto): UserProfileDto

    @PUT("api/v1/users/{userId}")
    suspend fun updateUser(@Path("userId") userId: Long, @Body request: JsonObject): UserProfileDto

    @POST("api/v1/users/{userId}/devices")
    suspend fun assignDevice(
        @Path("userId") userId: Long,
        @Body request: AssignDeviceRequestDto
    ): AssignedDeviceSummaryDto

    @GET("api/v1/devices/{deviceMac}/auth-key")
    suspend fun getDeviceAuthKey(@Path("deviceMac") deviceMac: String): DeviceAuthKeyResponseDto

    @PUT("api/v1/devices/{deviceMac}/auth-key")
    suspend fun updateDeviceAuthKey(
        @Path("deviceMac") deviceMac: String,
        @Body request: DeviceAuthKeyUpdateRequestDto
    ): DeviceAuthKeyUpdateResponseDto

    @GET("api/v1/users/{userId}/avatar")
    suspend fun getUserAvatar(@Path("userId") userId: Long): RetrofitResponse<ResponseBody>

    @Multipart
    @PUT("api/v1/users/{userId}/avatar")
    suspend fun uploadUserAvatar(@Path("userId") userId: Long, @Part file: MultipartBody.Part): UserProfileDto

    @DELETE("api/v1/users/{userId}/avatar")
    suspend fun deleteUserAvatar(@Path("userId") userId: Long): UserProfileDto

    @GET("api/v1/scales")
    suspend fun getScales(): ScaleListResponseDto

    @POST("api/v1/scales/{mac}/sync")
    suspend fun syncScaleNow(@Path("mac") mac: String): ScaleSyncNowResponseDto

    @POST("api/v1/sync/mobile/push")
    suspend fun mobilePush(
        @Query("user") userSlug: String?,
        @Body request: MobileSyncPushRequestDto
    ): MobileSyncPushResponseDto

    @GET("api/v1/sync/mobile/pull")
    suspend fun mobilePull(
        @Query("user") userSlug: String?,
        @Query("since_utc") sinceUtc: Long = 0L,
        @Query("retention_days") retentionDays: Int = 30,
        @Query("include_intraday") includeIntraday: Boolean = true,
        @Query("cursor") cursor: String? = null,
        @Query("page_days") pageDays: Int? = null,
        @Query("client_id") clientId: String? = null,
        @Query("device_label") deviceLabel: String? = null,
        @Query("app_version") appVersion: String? = null
    ): MobileSyncPullResponseDto

    @POST("api/v1/diet/estimate-text")
    suspend fun estimateMealText(
        @Body request: EstimateTextRequestDto,
        @Query("user_id") userId: String? = null
    ): EstimatedNutritionResponseDto

    @POST("api/v1/diet/estimate-photo")
    suspend fun estimateMealPhoto(
        @Body request: EstimatePhotoRequestDto,
        @Query("user_id") userId: String? = null
    ): EstimatedNutritionResponseDto

    @GET("api/v1/diet/barcode/{code}")
    suspend fun lookupBarcode(@Path("code") code: String, @Query("user_id") userId: String? = null): FoodItemResponseDto

    @POST("api/v1/diet/pending-photos/{clientUuid}/image")
    suspend fun uploadPendingMealPhotoImage(
        @Path("clientUuid") clientUuid: String,
        @Body body: RequestBody,
        @Query("user_id") userId: String? = null
    ): ResponseBody

    @GET("api/v1/diet/pending-photos/{clientUuid}/image")
    suspend fun downloadPendingMealPhotoImage(
        @Path("clientUuid") clientUuid: String,
        @Query("user_id") userId: String? = null
    ): RetrofitResponse<ResponseBody>
}

/**
 * Provides the current Bearer token synchronously to [AuthInterceptor] without `runBlocking`.
 */
interface BearerTokenProvider {
    fun currentToken(): String?
    suspend fun refreshFromStore(): String?
    fun updateCachedToken(token: String?)
}

class SecureTokenProvider(private val secureTokenStore: SecureTokenStore) : BearerTokenProvider {
    @Volatile
    private var cachedToken: String? = null

    override fun currentToken(): String? = cachedToken

    override suspend fun refreshFromStore(): String? {
        val loaded = secureTokenStore.getToken()
        cachedToken = loaded
        return loaded
    }

    override fun updateCachedToken(token: String?) {
        cachedToken = token?.trim()?.takeIf { it.isNotEmpty() }
    }
}

class AuthInterceptor(private val tokenProvider: () -> String?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val token = tokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
        val request = if (token != null && original.header(AUTHORIZATION_HEADER) == null) {
            original.newBuilder()
                .header(AUTHORIZATION_HEADER, "Bearer $token")
                .build()
        } else {
            original
        }
        return chain.proceed(request)
    }

    companion object {
        const val AUTHORIZATION_HEADER = "Authorization"
    }
}

/**
 * Builds and caches [WatchApiService] instances per normalized base URL and timeout profile,
 * sharing a single OkHttp connection pool while redacting `Authorization` headers in logs.
 */
class WatchApiClientFactory(
    private val tokenProvider: BearerTokenProvider,
    logger: HttpLoggingInterceptor.Logger = HttpLoggingInterceptor.Logger.DEFAULT,
    enableDebugLogging: Boolean = BuildConfig.DEBUG
) {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val loggingInterceptor: HttpLoggingInterceptor = HttpLoggingInterceptor(logger).apply {
        level = if (enableDebugLogging) {
            HttpLoggingInterceptor.Level.HEADERS
        } else {
            HttpLoggingInterceptor.Level.NONE
        }
        redactHeader(AuthInterceptor.AUTHORIZATION_HEADER)
    }

    val baseOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor { tokenProvider.currentToken() })
        .addInterceptor(loggingInterceptor)
        .connectTimeout(DEFAULT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(DEFAULT_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .writeTimeout(DEFAULT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    private val probeOkHttpClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private val serviceCache = ConcurrentHashMap<String, WatchApiService>()
    private val probeServiceCache = ConcurrentHashMap<String, WatchApiService>()

    fun createService(baseUrl: String): WatchApiService {
        val normalized = normalizeBaseUrl(baseUrl)
        return serviceCache.getOrPut(normalized) {
            buildRetrofit(normalized, baseOkHttpClient).create(WatchApiService::class.java)
        }
    }

    fun createProbeService(baseUrl: String): WatchApiService {
        val normalized = normalizeBaseUrl(baseUrl)
        return probeServiceCache.getOrPut(normalized) {
            buildRetrofit(normalized, probeOkHttpClient).create(WatchApiService::class.java)
        }
    }

    fun createServiceWithTokenOverride(
        baseUrl: String,
        overrideToken: String?,
        probeTimeout: Boolean = false
    ): WatchApiService {
        val normalized = normalizeBaseUrl(baseUrl)
        val clientBuilder = (if (probeTimeout) probeOkHttpClient else baseOkHttpClient).newBuilder()
        clientBuilder.interceptors().clear()
        clientBuilder
            .addInterceptor(AuthInterceptor { overrideToken })
            .addInterceptor(loggingInterceptor)
        return buildRetrofit(normalized, clientBuilder.build()).create(WatchApiService::class.java)
    }

    private fun buildRetrofit(normalizedBaseUrl: String, client: OkHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(normalizedBaseUrl)
        .client(client)
        .addConverterFactory(json.asConverterFactory(JSON_MEDIA_TYPE))
        .build()

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
        const val PROBE_TIMEOUT_MS = 1_500L
        const val DEFAULT_TIMEOUT_SEC = 15L
        const val DEFAULT_READ_TIMEOUT_SEC = 30L

        fun normalizeBaseUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                "Server URL must start with http:// or https://"
            }
            return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
        }
    }
}
