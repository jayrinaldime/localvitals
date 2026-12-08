package com.watchcompanion.app.data.diet

import com.watchcompanion.app.BuildConfig
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class OpenFoodFactsClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: HttpOpenFoodFactsClient

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = HttpOpenFoodFactsClient(baseUrl = server.url("/").toString())
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun lookupProduct_parsesServingNutrimentsAndSendsUserAgent() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "status": 1,
                      "product": {
                        "product_name": "Greek Yogurt",
                        "brands": "Fage",
                        "serving_size": "170 g",
                        "serving_quantity": 170,
                        "nutriments": {
                          "energy-kcal_serving": 90,
                          "energy-kcal_100g": 53,
                          "proteins_serving": 18.0,
                          "carbohydrates_serving": 5.0,
                          "fat_serving": 0.0,
                          "fiber_serving": 0.0,
                          "sugars_serving": 5.0,
                          "sodium_serving": 0.065
                        }
                      }
                    }
                    """.trimIndent()
                )
        )

        val result = client.lookupProduct("0123456789012")
        val found = assertInstanceOf(OpenFoodFactsLookupResult.Found::class.java, result)
        assertEquals("0123456789012", found.barcode)
        assertEquals("Greek Yogurt", found.name)
        assertEquals("Fage", found.brand)
        assertEquals("170 g", found.servingSizeLabel)
        assertEquals(170.0, found.servingGrams)
        assertEquals(90.0, found.kcal, 0.01)
        assertEquals(18.0, found.proteinG!!, 0.01)
        assertEquals(5.0, found.carbsG!!, 0.01)
        assertEquals(0.0, found.fatG!!, 0.01)
        assertEquals(0.0, found.fiberG!!, 0.01)
        assertEquals(5.0, found.sugarG!!, 0.01)
        assertEquals(65.0, found.sodiumMg!!, 0.01)

        val recorded = server.takeRequest()
        assertEquals("/api/v2/product/0123456789012.json", recorded.path)
        assertEquals(
            "WatchCompanion/${BuildConfig.VERSION_NAME} (Android)",
            recorded.getHeader("User-Agent")
        )
    }

    @Test
    fun lookupProduct_fallsBackTo100gKjAndSaltConversion() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "status": 1,
                      "product": {
                        "product_name": "Salted Crackers",
                        "serving_quantity": "30",
                        "nutriments": {
                          "energy-kj_100g": 1673.6,
                          "proteins_100g": 8.5,
                          "carbohydrates_100g": 70.0,
                          "fat_100g": 10.0,
                          "salt_100g": 1.5
                        }
                      }
                    }
                    """.trimIndent()
                )
        )

        val result = client.lookupProduct("4901234567890")
        val found = assertInstanceOf(OpenFoodFactsLookupResult.Found::class.java, result)
        assertEquals("Salted Crackers", found.name)
        assertEquals("", found.brand)
        assertEquals("100g", found.servingSizeLabel)
        assertEquals(30.0, found.servingGrams)
        assertEquals(400.0, found.kcal, 0.1)
        assertEquals(8.5, found.proteinG!!, 0.01)
        assertEquals(70.0, found.carbsG!!, 0.01)
        assertEquals(10.0, found.fatG!!, 0.01)
        assertNull(found.fiberG)
        assertNull(found.sugarG)
        assertEquals(1.5 * 393.4, found.sodiumMg!!, 0.1)
    }

    @Test
    fun lookupProduct_statusZeroAnd404ReturnNotFound() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status": 0}"""))
        val statusZero = client.lookupProduct("0000000000000")
        assertEquals(OpenFoodFactsLookupResult.NotFound("0000000000000"), statusZero)

        server.enqueue(MockResponse().setResponseCode(404))
        val notFound404 = client.lookupProduct("9999999999999")
        assertEquals(OpenFoodFactsLookupResult.NotFound("9999999999999"), notFound404)
    }

    @Test
    fun lookupProduct_500ReturnsHttpError() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("Internal Server Error"))
        val result = client.lookupProduct("1111111111111")
        assertEquals(OpenFoodFactsLookupResult.HttpError("1111111111111", 500), result)
    }

    @Test
    fun lookupProduct_ioExceptionReturnsNetworkError() = runTest {
        server.shutdown()
        val result = client.lookupProduct("2222222222222")
        val networkError = assertInstanceOf(OpenFoodFactsLookupResult.NetworkError::class.java, result)
        assertEquals("2222222222222", networkError.barcode)
    }
}
