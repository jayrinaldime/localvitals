package com.watchcompanion.app.data.remote

import com.watchcompanion.app.core.CoroutineDispatchers
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.dto.UserProfileDto
import com.watchcompanion.app.data.remote.dto.VersionResponseDto
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import retrofit2.HttpException

sealed interface ReachabilityResult {
    data class LocalLan(val baseUrl: String, val version: VersionResponseDto) : ReachabilityResult

    data class RemoteVpn(val baseUrl: String, val version: VersionResponseDto) : ReachabilityResult

    data class AuthFailed(val baseUrl: String, val isLan: Boolean, val httpCode: Int) : ReachabilityResult

    data class Unreachable(val localError: String? = null, val remoteError: String? = null) : ReachabilityResult

    data object NotConfigured : ReachabilityResult
}

sealed interface ConnectionTestResult {
    data class Success(
        val baseUrl: String,
        val isLan: Boolean,
        val version: VersionResponseDto,
        val profiles: List<UserProfileDto>
    ) : ConnectionTestResult

    data class AuthError(val httpCode: Int, val message: String) : ConnectionTestResult

    data class Failure(val message: String) : ConnectionTestResult
}

/**
 * Resolves the active server endpoint by probing Local Home LAN first (`1.5s` timeout)
 * and automatically falling back to the optional Remote/VPN URL when away from home.
 */
class ServerEndpointResolver(
    private val preferencesRepository: PreferencesRepository,
    private val tokenProvider: BearerTokenProvider,
    private val apiClientFactory: WatchApiClientFactory,
    private val dispatchers: CoroutineDispatchers
) {
    suspend fun resolveEndpoint(): ReachabilityResult = withContext(dispatchers.io) {
        tokenProvider.refreshFromStore()
        val prefs = preferencesRepository.preferencesFlow.first()
        resolveUrls(
            localUrl = prefs.localServerUrl,
            remoteUrl = prefs.remoteServerUrl,
            overrideToken = null,
            useOverrideToken = false
        )
    }

    suspend fun testConnection(localUrl: String, remoteUrl: String, token: String?): ConnectionTestResult =
        withContext(dispatchers.io) {
            val cleanLocal = localUrl.trim()
            val cleanRemote = remoteUrl.trim()
            if (cleanLocal.isEmpty() && cleanRemote.isEmpty()) {
                return@withContext ConnectionTestResult.Failure("Enter at least one server URL.")
            }

            val reachability = resolveUrls(
                localUrl = cleanLocal,
                remoteUrl = cleanRemote,
                overrideToken = token,
                useOverrideToken = true
            )
            when (reachability) {
                is ReachabilityResult.LocalLan -> fetchProfilesAfterProbe(
                    baseUrl = reachability.baseUrl,
                    isLan = true,
                    version = reachability.version,
                    token = token
                )
                is ReachabilityResult.RemoteVpn -> fetchProfilesAfterProbe(
                    baseUrl = reachability.baseUrl,
                    isLan = false,
                    version = reachability.version,
                    token = token
                )
                is ReachabilityResult.AuthFailed -> ConnectionTestResult.AuthError(
                    httpCode = reachability.httpCode,
                    message = "Authentication failed (HTTP ${reachability.httpCode}). Check your API token."
                )
                is ReachabilityResult.Unreachable -> ConnectionTestResult.Failure(
                    reachability.localError
                        ?: reachability.remoteError
                        ?: "Could not reach server."
                )
                ReachabilityResult.NotConfigured -> ConnectionTestResult.Failure(
                    "Enter at least one server URL."
                )
            }
        }

    private suspend fun fetchProfilesAfterProbe(
        baseUrl: String,
        isLan: Boolean,
        version: VersionResponseDto,
        token: String?
    ): ConnectionTestResult = try {
        val service = apiClientFactory.createServiceWithTokenOverride(baseUrl, token, probeTimeout = false)
        val profiles = service.getUsers()
        ConnectionTestResult.Success(
            baseUrl = baseUrl,
            isLan = isLan,
            version = version,
            profiles = profiles
        )
    } catch (exc: HttpException) {
        if (exc.code() == HTTP_UNAUTHORIZED || exc.code() == HTTP_FORBIDDEN) {
            ConnectionTestResult.AuthError(
                httpCode = exc.code(),
                message = "Authentication failed (HTTP ${exc.code()}). Check your API token."
            )
        } else {
            ConnectionTestResult.Failure("Server returned HTTP ${exc.code()}.")
        }
    } catch (exc: IOException) {
        ConnectionTestResult.Failure(exc.message ?: "Network error while loading profiles.")
    } catch (exc: IllegalArgumentException) {
        ConnectionTestResult.Failure(exc.message ?: "Invalid server URL.")
    }

    private suspend fun resolveUrls(
        localUrl: String,
        remoteUrl: String,
        overrideToken: String?,
        useOverrideToken: Boolean
    ): ReachabilityResult {
        val cleanLocal = localUrl.trim()
        val cleanRemote = remoteUrl.trim()
        if (cleanLocal.isEmpty() && cleanRemote.isEmpty()) {
            return ReachabilityResult.NotConfigured
        }

        val localOutcome = cleanLocal.takeIf { it.isNotEmpty() }?.let {
            probeSingle(it, isLan = true, overrideToken = overrideToken, useOverrideToken = useOverrideToken)
        }
        val localResult = localOutcome?.toReachability(isLan = true)
        if (localResult != null) {
            return localResult
        }

        val remoteOutcome = cleanRemote.takeIf { it.isNotEmpty() }?.let {
            probeSingle(it, isLan = false, overrideToken = overrideToken, useOverrideToken = useOverrideToken)
        }
        return remoteOutcome?.toReachability(isLan = false)
            ?: ReachabilityResult.Unreachable(
                localError = (localOutcome as? ProbeOutcome.Failed)?.reason,
                remoteError = (remoteOutcome as? ProbeOutcome.Failed)?.reason
            )
    }

    private fun ProbeOutcome.toReachability(isLan: Boolean): ReachabilityResult? = when (this) {
        is ProbeOutcome.Reachable -> if (isLan) {
            ReachabilityResult.LocalLan(baseUrl, version)
        } else {
            ReachabilityResult.RemoteVpn(baseUrl, version)
        }
        is ProbeOutcome.AuthFailed -> ReachabilityResult.AuthFailed(baseUrl, isLan, httpCode)
        is ProbeOutcome.Failed -> null
    }

    private suspend fun probeSingle(
        rawUrl: String,
        isLan: Boolean,
        overrideToken: String?,
        useOverrideToken: Boolean
    ): ProbeOutcome {
        val normalized = try {
            WatchApiClientFactory.normalizeBaseUrl(rawUrl)
        } catch (exc: IllegalArgumentException) {
            return ProbeOutcome.Failed(exc.message ?: "Invalid URL")
        }

        return try {
            val service = if (useOverrideToken) {
                apiClientFactory.createServiceWithTokenOverride(normalized, overrideToken, probeTimeout = false)
            } else if (isLan) {
                apiClientFactory.createProbeService(normalized)
            } else {
                apiClientFactory.createService(normalized)
            }
            val version = service.getVersion()
            ProbeOutcome.Reachable(baseUrl = normalized.trimEnd('/'), version = version)
        } catch (exc: HttpException) {
            if (exc.code() == HTTP_UNAUTHORIZED || exc.code() == HTTP_FORBIDDEN) {
                ProbeOutcome.AuthFailed(baseUrl = normalized.trimEnd('/'), httpCode = exc.code())
            } else {
                ProbeOutcome.Failed("HTTP ${exc.code()}")
            }
        } catch (exc: IOException) {
            ProbeOutcome.Failed(exc.message ?: "Network unreachable")
        }
    }

    private sealed interface ProbeOutcome {
        data class Reachable(val baseUrl: String, val version: VersionResponseDto) : ProbeOutcome
        data class AuthFailed(val baseUrl: String, val httpCode: Int) : ProbeOutcome
        data class Failed(val reason: String) : ProbeOutcome
    }

    companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
    }
}
