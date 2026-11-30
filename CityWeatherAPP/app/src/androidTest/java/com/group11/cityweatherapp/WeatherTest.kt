package com.group11.cityweatherapp

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherTest {
    @Test
    fun parsesTempAndHumidity() = assertEquals(
        Weather(19.94, 28),
        parseWeather("""{"main":{"temp":19.94,"humidity":28},"name":"Hsinchu"}""")
    )

    @Test(expected = JSONException::class)
    fun rejectsMissingMain() {
        parseWeather("{}")
    }

    @Test
    fun hasAllTwentyCities() = assertEquals(20, cities.map { it.english }.toSet().size)
}
