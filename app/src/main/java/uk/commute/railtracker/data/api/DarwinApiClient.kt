package uk.commute.railtracker.data.api

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import uk.commute.railtracker.domain.logic.DarwinErrorMapper
import uk.commute.railtracker.domain.logic.HtmlSanitizer
import uk.commute.railtracker.domain.logic.TrainStatusClassifier
import uk.commute.railtracker.domain.model.DirectionSource
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.TrainService
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(
        val message: String,
        val httpCode: Int? = null,
        val isMissingApiKey: Boolean = false,
    ) : ApiResult<Nothing>()
}

class DarwinApiClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = defaultJson(),
    private val baseUrl: HttpUrl = BASE_URL.toHttpUrl(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val logWarning: (String, Throwable) -> Unit = { msg, err ->
        runCatching { Log.w(TAG, msg, err) }
    },
) {
    suspend fun fetchDepartures(
        originCrs: String,
        destinationCrs: String,
        apiKey: String,
        delayThresholdMinutes: Int = 3,
        directionSource: DirectionSource = DirectionSource.AUTO_CACHED,
        resolvedDirection: ResolvedDirection = ResolvedDirection.HOME_TO_WORK,
        fallbackOriginName: String = originCrs,
        fallbackDestinationName: String = destinationCrs,
    ): ApiResult<LiveBoardData> {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return ApiResult.Error(
                message = "Rail Data Marketplace API key is not configured. Add it in Settings.",
                isMissingApiKey = true,
            )
        }

        val url = baseUrl.newBuilder()
            .addPathSegment(originCrs.trim().uppercase())
            .addQueryParameter("numRows", NUM_ROWS.toString())
            .addQueryParameter("filterCrs", destinationCrs.trim().uppercase())
            .addQueryParameter("filterType", "to")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("x-apikey", trimmedKey)
            .header("Accept", "application/json")
            .get()
            .build()

        return withContext(Dispatchers.IO) {
            try {
                httpClient.newCall(request).awaitResponse().use { response ->
                    val bodyString = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val errorMsg = when (response.code) {
                            401, 403 -> "Invalid or unauthorized API key (HTTP ${response.code}). Check your Rail Data Marketplace key."
                            404 -> "Station board not found for $originCrs → $destinationCrs (HTTP 404)."
                            429 -> "Rate limit exceeded (HTTP 429). Please try again shortly."
                            in 500..599 -> "National Rail live data service error (HTTP ${response.code})."
                            else -> "Request failed (HTTP ${response.code})."
                        }
                        return@withContext ApiResult.Error(
                            message = errorMsg,
                            httpCode = response.code,
                        )
                    }

                    val dto = json.decodeFromString<DarwinDepartureBoardDto>(bodyString)
                    val mapped = mapBoardDto(
                        dto = dto,
                        originCrs = originCrs.trim().uppercase(),
                        destinationCrs = destinationCrs.trim().uppercase(),
                        delayThresholdMinutes = delayThresholdMinutes,
                        directionSource = directionSource,
                        resolvedDirection = resolvedDirection,
                        fallbackOriginName = fallbackOriginName,
                        fallbackDestinationName = fallbackDestinationName,
                    )
                    ApiResult.Success(mapped)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                logWarning("Darwin API network error for $originCrs -> $destinationCrs", e)
                ApiResult.Error(message = DarwinErrorMapper.userMessageFor(e))
            } catch (e: Exception) {
                logWarning("Darwin API parse error for $originCrs -> $destinationCrs", e)
                ApiResult.Error(message = DarwinErrorMapper.userMessageFor(e))
            }
        }
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response) { _, _, _ -> response.close() }
                    } else {
                        response.close()
                    }
                }
            },
        )
    }

    internal fun mapBoardDto(
        dto: DarwinDepartureBoardDto,
        originCrs: String,
        destinationCrs: String,
        delayThresholdMinutes: Int,
        directionSource: DirectionSource,
        resolvedDirection: ResolvedDirection,
        fallbackOriginName: String,
        fallbackDestinationName: String,
    ): LiveBoardData {
        val cleanedMessages = dto.nrccMessages.orEmpty()
            .mapNotNull { HtmlSanitizer.stripHtml(it.value).takeIf { cleaned -> cleaned.isNotBlank() } }
            .distinct()

        val validTrains = dto.trainServices.orEmpty()
            .asSequence()
            .filter { isValidUpcomingTrain(it) }
            .take(MAX_DISPLAY_TRAINS)
            .mapIndexed { index, service ->
                val std = service.std.orEmpty().trim()
                val etd = service.etd?.trim().orEmpty().ifEmpty { "On time" }
                val (status, delayMinutes) = TrainStatusClassifier.classify(
                    std = std,
                    etd = etd,
                    isCancelled = service.isCancelled,
                    delayThresholdMinutes = delayThresholdMinutes,
                )
                val platform = service.platform?.trim().takeUnless { it.isNullOrEmpty() } ?: "TBC"
                val arrival = extractArrivalAtDestination(service, destinationCrs)

                TrainService(
                    serviceId = service.serviceID?.takeIf { it.isNotBlank() } ?: "$originCrs-$std-$index",
                    std = std,
                    etd = etd,
                    platform = platform,
                    operator = service.operator?.trim().orEmpty().ifEmpty { "National Rail" },
                    status = status,
                    delayMinutes = delayMinutes,
                    cancelReason = service.cancelReason?.trim()?.takeIf { it.isNotEmpty() },
                    delayReason = service.delayReason?.trim()?.takeIf { it.isNotEmpty() },
                    estimatedArrivalAtDestination = arrival,
                )
            }
            .toList()

        return LiveBoardData(
            originCrs = dto.crs?.trim()?.uppercase().orEmpty().ifEmpty { originCrs },
            originName = dto.locationName?.trim().orEmpty().ifEmpty { fallbackOriginName },
            destinationCrs = dto.filtercrs?.trim()?.uppercase().orEmpty().ifEmpty { destinationCrs },
            destinationName = dto.filterLocationName?.trim().orEmpty().ifEmpty { fallbackDestinationName },
            generatedAt = dto.generatedAt.orEmpty(),
            updatedEpochMillis = clockMillis(),
            nrccMessages = cleanedMessages,
            trains = validTrains,
            directionSource = directionSource,
            resolvedDirection = resolvedDirection,
        )
    }

    private fun isValidUpcomingTrain(service: DarwinTrainServiceDto): Boolean {
        val std = service.std?.trim()
        if (std.isNullOrEmpty()) return false

        // Exclude departed trains
        if (!service.atd.isNullOrBlank()) return false
        if (service.etd?.trim().equals("Departed", ignoreCase = true)) return false

        // Exclude rail replacement buses / ferries
        val typeText = (service.serviceType as? JsonPrimitive)?.content?.trim()?.lowercase()
        if (typeText == "bus" || typeText == "ferry" || typeText == "1" || typeText == "2") {
            return false
        }
        if (service.platform?.trim().equals("BUS", ignoreCase = true)) {
            return false
        }
        if (service.operator?.contains("rail replacement", ignoreCase = true) == true) {
            return false
        }

        return true
    }

    private fun extractArrivalAtDestination(
        service: DarwinTrainServiceDto,
        destinationCrs: String,
    ): String? {
        val callingPoint = service.subsequentCallingPoints.orEmpty()
            .asSequence()
            .flatMap { it.callingPoint.orEmpty().asSequence() }
            .firstOrNull { it.crs.equals(destinationCrs, ignoreCase = true) }
            ?: return null

        if (callingPoint.isCancelled || callingPoint.et.equals("Cancelled", ignoreCase = true)) {
            return "Cancelled"
        }

        val actual = callingPoint.at?.trim()
        if (!actual.isNullOrEmpty()) {
            return if (actual.equals("On time", ignoreCase = true)) {
                callingPoint.st?.trim()
            } else {
                actual
            }
        }

        val estimated = callingPoint.et?.trim()
        if (!estimated.isNullOrEmpty()) {
            return if (estimated.equals("On time", ignoreCase = true)) {
                callingPoint.st?.trim()
            } else {
                estimated
            }
        }

        return callingPoint.st?.trim()?.takeIf { it.isNotEmpty() }
    }

    companion object {
        private const val TAG = "DarwinApiClient"
        const val BASE_URL =
            "https://api1.raildata.org.uk/1010-live-departure-board-dep1_2/LDBWS/api/20220120/GetDepBoardWithDetails/"
        const val NUM_ROWS = 6
        const val MAX_DISPLAY_TRAINS = 3

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
