package uk.commute.railtracker.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class DirectionMode {
    AUTO_LOCATION,
    HOME_TO_WORK,
    WORK_TO_HOME,
}

@Serializable
enum class ResolvedDirection {
    HOME_TO_WORK,
    WORK_TO_HOME;

    fun flipped(): ResolvedDirection = when (this) {
        HOME_TO_WORK -> WORK_TO_HOME
        WORK_TO_HOME -> HOME_TO_WORK
    }
}

@Serializable
enum class DirectionSource {
    AUTO_NEAR_HOME,
    AUTO_NEAR_WORK,
    AUTO_CACHED,
    AUTO_SWAPPED,
    MANUAL_HOME_TO_WORK,
    MANUAL_WORK_TO_HOME;

    fun badgeLabel(): String = when (this) {
        AUTO_NEAR_HOME -> "Auto: Near Home"
        AUTO_NEAR_WORK -> "Auto: Near Work"
        AUTO_CACHED -> "Auto: Cached"
        AUTO_SWAPPED -> "Auto: Swapped"
        MANUAL_HOME_TO_WORK, MANUAL_WORK_TO_HOME -> "Manual"
    }
}

data class ActiveRoute(
    val origin: Station,
    val destination: Station,
    val resolvedDirection: ResolvedDirection,
    val source: DirectionSource,
)

@Serializable
enum class TrainStatus {
    ON_TIME,
    DELAYED,
    CANCELLED,
}

@Serializable
data class TrainService(
    val serviceId: String,
    val std: String,
    val etd: String,
    val platform: String,
    val operator: String,
    val status: TrainStatus,
    val delayMinutes: Int? = null,
    val cancelReason: String? = null,
    val delayReason: String? = null,
    val estimatedArrivalAtDestination: String? = null,
)

@Serializable
data class LiveBoardData(
    val originCrs: String,
    val originName: String,
    val destinationCrs: String,
    val destinationName: String,
    val generatedAt: String,
    val updatedEpochMillis: Long,
    val nrccMessages: List<String> = emptyList(),
    val trains: List<TrainService> = emptyList(),
    val directionSource: DirectionSource = DirectionSource.AUTO_CACHED,
    val resolvedDirection: ResolvedDirection = ResolvedDirection.HOME_TO_WORK,
)
