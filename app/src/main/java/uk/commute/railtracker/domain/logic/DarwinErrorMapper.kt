package uk.commute.railtracker.domain.logic

import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Maps raw network and parsing exceptions into safe, user-friendly messages without
 * leaking internal hostnames, JSON field names, or stack fragments (L4).
 */
object DarwinErrorMapper {
    const val MSG_NO_INTERNET = "No internet connection."
    const val MSG_TIMEOUT = "Rail data service timed out."
    const val MSG_UNEXPECTED_DATA = "Received unexpected data from the rail service."
    const val MSG_CANNOT_REACH = "Couldn't reach the rail data service."

    fun userMessageFor(throwable: Throwable): String {
        return when (throwable) {
            is UnknownHostException, is ConnectException -> MSG_NO_INTERNET
            is SocketTimeoutException -> MSG_TIMEOUT
            is SerializationException -> MSG_UNEXPECTED_DATA
            is IOException -> MSG_CANNOT_REACH
            else -> MSG_UNEXPECTED_DATA
        }
    }
}
