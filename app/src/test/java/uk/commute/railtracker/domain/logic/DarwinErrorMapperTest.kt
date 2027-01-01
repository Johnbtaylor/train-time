package uk.commute.railtracker.domain.logic

import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class DarwinErrorMapperTest {

    @Test
    fun `maps network and serialization exceptions to friendly messages without leaking hostnames`() {
        val dns = UnknownHostException("Unable to resolve host \"api1.raildata.org.uk\": No address")
        val dnsMsg = DarwinErrorMapper.userMessageFor(dns)
        assertEquals(DarwinErrorMapper.MSG_NO_INTERNET, dnsMsg)
        assertFalse(dnsMsg.contains("raildata"))

        assertEquals(
            DarwinErrorMapper.MSG_NO_INTERNET,
            DarwinErrorMapper.userMessageFor(ConnectException("Failed to connect to 1.2.3.4")),
        )
        assertEquals(
            DarwinErrorMapper.MSG_TIMEOUT,
            DarwinErrorMapper.userMessageFor(SocketTimeoutException("Read timed out")),
        )
        assertEquals(
            DarwinErrorMapper.MSG_UNEXPECTED_DATA,
            DarwinErrorMapper.userMessageFor(SerializationException("Unexpected JSON token at offset 42")),
        )
        assertEquals(
            DarwinErrorMapper.MSG_CANNOT_REACH,
            DarwinErrorMapper.userMessageFor(IOException("Stream reset")),
        )
    }
}
