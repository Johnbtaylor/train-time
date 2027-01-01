package uk.commute.railtracker.notifications

import uk.commute.railtracker.domain.logic.TrainStatusClassifier
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.TrainService
import uk.commute.railtracker.domain.model.TrainStatus

data class DisruptionNotificationPayload(
    val title: String,
    val summary: String,
    val disruptedCount: Int,
)

object NotificationFormatter {
    /**
     * Evaluates the next 3 trains in [board] against [delayThresholdMinutes].
     * Returns null if ALL trains are on time (no notification should be posted).
     * Otherwise returns a concise notification title & summary, e.g.:
     * "07:42 to Euston CANCELLED; 08:02 delayed (08:11)"
     */
    fun buildDisruptionPayload(
        board: LiveBoardData,
        delayThresholdMinutes: Int,
    ): DisruptionNotificationPayload? {
        val nextThree = board.trains.take(3)
        if (nextThree.isEmpty()) return null

        val disrupted = nextThree.mapNotNull { train ->
            val (status, delayMins) = TrainStatusClassifier.classify(
                std = train.std,
                etd = train.etd,
                isCancelled = train.status == TrainStatus.CANCELLED,
                delayThresholdMinutes = delayThresholdMinutes,
            )
            when (status) {
                TrainStatus.CANCELLED -> train to (status to delayMins)
                TrainStatus.DELAYED -> train to (status to delayMins)
                TrainStatus.ON_TIME -> null
            }
        }

        if (disrupted.isEmpty()) return null

        val shortDest = shortenDestinationName(board.destinationName)
        val hasCancelled = disrupted.any { it.second.first == TrainStatus.CANCELLED }
        val title = when {
            hasCancelled && disrupted.size == 1 -> "Train Cancelled: ${board.originCrs} → ${board.destinationCrs}"
            hasCancelled -> "Train Disruptions: ${board.originCrs} → ${board.destinationCrs}"
            else -> "Train Delays: ${board.originCrs} → ${board.destinationCrs}"
        }

        val summary = disrupted.mapIndexed { idx, (train, statusPair) ->
            formatTrainSegment(
                train = train,
                status = statusPair.first,
                includeDestination = idx == 0,
                shortDestination = shortDest,
            )
        }.joinToString("; ")

        return DisruptionNotificationPayload(
            title = title,
            summary = summary,
            disruptedCount = disrupted.size,
        )
    }

    private fun formatTrainSegment(
        train: TrainService,
        status: TrainStatus,
        includeDestination: Boolean,
        shortDestination: String,
    ): String {
        val prefix = if (includeDestination) "${train.std} to $shortDestination" else train.std
        return when (status) {
            TrainStatus.CANCELLED -> "$prefix CANCELLED"
            TrainStatus.DELAYED -> {
                val etd = train.etd.trim()
                if (etd.equals("Delayed", ignoreCase = true) || etd.isEmpty()) {
                    "$prefix delayed"
                } else {
                    "$prefix delayed ($etd)"
                }
            }
            TrainStatus.ON_TIME -> "$prefix on time"
        }
    }

    internal fun shortenDestinationName(name: String): String {
        val trimmed = name.trim()
        return if (trimmed.startsWith("London ", ignoreCase = true) && trimmed.length > 7) {
            trimmed.substring(7)
        } else {
            trimmed
        }
    }
}
