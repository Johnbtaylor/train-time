package uk.commute.railtracker.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import uk.commute.railtracker.domain.model.TrainStatus
import java.util.concurrent.TimeUnit

class DarwinApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: DarwinApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = DarwinApiClient(
            baseUrl = server.url("/1010-live-departure-board-dep1_2/LDBWS/api/20220120/GetDepBoardWithDetails/"),
            clockMillis = { 1700000000000L },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `sends required headers and query params, filters buses and departed trains, returns top 3`() = runTest {
        val sampleJson = """
            {
              "generatedAt": "2026-05-01T07:35:00+01:00",
              "locationName": "Kings Langley",
              "crs": "KGL",
              "filterLocationName": "London Euston",
              "filtercrs": "EUS",
              "nrccMessages": [
                { "Value": "<p>Delays due to signalling fault &amp; speed restrictions.</p>" }
              ],
              "trainServices": [
                {
                  "serviceID": "departed-1",
                  "std": "07:20",
                  "etd": "Departed",
                  "atd": "07:21",
                  "platform": "1",
                  "operator": "London Northwestern Railway"
                },
                {
                  "serviceID": "bus-1",
                  "std": "07:30",
                  "etd": "On time",
                  "platform": "BUS",
                  "serviceType": "bus",
                  "operator": "Rail Replacement Bus"
                },
                {
                  "serviceID": "svc-1",
                  "std": "07:42",
                  "etd": "On time",
                  "platform": "2",
                  "operator": "London Northwestern Railway",
                  "isCancelled": false,
                  "subsequentCallingPoints": [
                    {
                      "callingPoint": [
                        { "locationName": "Watford Junction", "crs": "WFJ", "st": "07:48", "et": "On time" },
                        { "locationName": "London Euston", "crs": "EUS", "st": "08:09", "et": "On time" }
                      ]
                    }
                  ]
                },
                {
                  "serviceID": "svc-2",
                  "std": "08:02",
                  "etd": "08:11",
                  "platform": null,
                  "operator": "London Northwestern Railway",
                  "isCancelled": false,
                  "delayReason": "Awaiting a member of train crew",
                  "subsequentCallingPoints": [
                    {
                      "callingPoint": [
                        { "locationName": "London Euston", "crs": "EUS", "st": "08:29", "et": "08:38" }
                      ]
                    }
                  ]
                },
                {
                  "serviceID": "svc-3",
                  "std": "08:22",
                  "etd": "Cancelled",
                  "platform": "2",
                  "operator": "London Northwestern Railway",
                  "isCancelled": true,
                  "cancelReason": "Fault on this train"
                },
                {
                  "serviceID": "svc-4",
                  "std": "08:42",
                  "etd": "On time",
                  "platform": "2",
                  "operator": "London Northwestern Railway"
                }
              ]
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleJson))

        val result = client.fetchDepartures(
            originCrs = "KGL",
            destinationCrs = "EUS",
            apiKey = "test-secret-key",
            delayThresholdMinutes = 3,
        )

        val recorded = server.takeRequest()
        assertEquals("test-secret-key", recorded.getHeader("x-apikey"))
        assertEquals("application/json", recorded.getHeader("Accept"))
        assertTrue(recorded.path!!.endsWith("/GetDepBoardWithDetails/KGL?numRows=6&filterCrs=EUS&filterType=to"))

        assertTrue(result is ApiResult.Success)
        val board = (result as ApiResult.Success).data
        assertEquals("KGL", board.originCrs)
        assertEquals("EUS", board.destinationCrs)
        assertEquals(listOf("Delays due to signalling fault & speed restrictions."), board.nrccMessages)
        assertEquals(3, board.trains.size)

        val first = board.trains[0]
        assertEquals("07:42", first.std)
        assertEquals(TrainStatus.ON_TIME, first.status)
        assertEquals("2", first.platform)
        assertEquals("08:09", first.estimatedArrivalAtDestination)

        val second = board.trains[1]
        assertEquals("08:02", second.std)
        assertEquals(TrainStatus.DELAYED, second.status)
        assertEquals(9, second.delayMinutes)
        assertEquals("TBC", second.platform)
        assertEquals("08:38", second.estimatedArrivalAtDestination)
        assertEquals("Awaiting a member of train crew", second.delayReason)

        val third = board.trains[2]
        assertEquals("08:22", third.std)
        assertEquals(TrainStatus.CANCELLED, third.status)
        assertEquals("Fault on this train", third.cancelReason)
    }

    @Test
    fun `missing api key returns error without network call`() = runTest {
        val result = client.fetchDepartures(
            originCrs = "KGL",
            destinationCrs = "EUS",
            apiKey = "   ",
        )
        assertTrue(result is ApiResult.Error)
        assertTrue((result as ApiResult.Error).isMissingApiKey)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `http 401 returns unauthorized error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("Unauthorized"))
        val result = client.fetchDepartures(
            originCrs = "KGL",
            destinationCrs = "EUS",
            apiKey = "bad-key",
        )
        assertTrue(result is ApiResult.Error)
        assertEquals(401, (result as ApiResult.Error).httpCode)
    }

    @Test
    fun `cancelling coroutine aborts in-flight HTTP call and propagates CancellationException`() = runTest {
        val requestStarted = java.util.concurrent.CountDownLatch(1)
        val releaseServer = java.util.concurrent.CountDownLatch(1)
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                requestStarted.countDown()
                releaseServer.await(5, TimeUnit.SECONDS)
                return MockResponse().setResponseCode(200).setBody("{}")
            }
        }

        var caughtCancellation = false
        val job = CoroutineScope(Dispatchers.IO).launch {
            try {
                client.fetchDepartures(
                    originCrs = "KGL",
                    destinationCrs = "EUS",
                    apiKey = "valid-key",
                )
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
        }

        try {
            assertTrue("Expected request to reach server", requestStarted.await(5, TimeUnit.SECONDS))
            job.cancel()
            job.join()
            assertTrue("Expected CancellationException to propagate", caughtCancellation)
        } finally {
            releaseServer.countDown()
        }
    }
}
