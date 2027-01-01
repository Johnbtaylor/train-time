package uk.commute.railtracker.data.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNames

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class DarwinDepartureBoardDto(
    val generatedAt: String? = null,
    val locationName: String? = null,
    val crs: String? = null,
    val filterLocationName: String? = null,
    @JsonNames("filterCrs")
    val filtercrs: String? = null,
    val nrccMessages: List<NrccMessageDto>? = null,
    val trainServices: List<DarwinTrainServiceDto>? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class NrccMessageDto(
    @JsonNames("Value", "message")
    val value: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class DarwinTrainServiceDto(
    @JsonNames("serviceId", "rsid")
    val serviceID: String? = null,
    val std: String? = null,
    val etd: String? = null,
    val atd: String? = null,
    val platform: String? = null,
    val operator: String? = null,
    val operatorCode: String? = null,
    val serviceType: JsonElement? = null,
    val isCancelled: Boolean = false,
    val cancelReason: String? = null,
    val delayReason: String? = null,
    val subsequentCallingPoints: List<CallingPointListDto>? = null,
)

@Serializable
data class CallingPointListDto(
    val callingPoint: List<CallingPointDto>? = null,
)

@Serializable
data class CallingPointDto(
    val locationName: String? = null,
    val crs: String? = null,
    val st: String? = null,
    val et: String? = null,
    val at: String? = null,
    val isCancelled: Boolean = false,
)
