package com.group11.cityweatherapp

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// 用經緯度查詢，避免同名或拼音不同的地點被 API 對錯
data class City(val english: String, val chinese: String, val lat: Double, val lon: Double) {
    val label get() = "$english $chinese"
}

val cities = listOf(
    City("Taipei", "台北市", 25.0375, 121.5637),
    City("New Taipei", "新北市", 25.0120, 121.4657),
    City("Taoyuan", "桃園市", 24.9937, 121.3010),
    City("Hsinchu", "新竹市", 24.8067, 120.9687),
    City("Miaoli", "苗栗縣 (苗栗市)", 24.5649, 120.8207),
    City("Taichung", "台中市", 24.1469, 120.6839),
    City("Changhua", "彰化縣 (彰化市)", 24.0755, 120.5440),
    City("Nantou", "南投縣 (南投市)", 23.9029, 120.6906),
    City("Yunlin", "雲林縣 (斗六市)", 23.7092, 120.5433),
    City("Chiayi", "嘉義市", 23.4800, 120.4491),
    City("Tainan", "台南市", 22.9922, 120.1850),
    City("Kaohsiung", "高雄市", 22.6203, 120.3120),
    City("Pingtung", "屏東縣 (屏東市)", 22.6713, 120.4881),
    City("Yilan", "宜蘭縣 (宜蘭市)", 24.7570, 121.7533),
    City("Hualien", "花蓮縣 (花蓮市)", 23.9769, 121.6044),
    City("Taitung", "台東縣 (台東市)", 22.7583, 121.1444),
    City("Keelung", "基隆市", 25.1283, 121.7419),
    City("Penghu", "澎湖縣 (馬公市)", 23.5654, 119.5863),
    City("Jingmen", "金門縣 (金城鎮)", 24.4341, 118.3171),
    City("Lianjiang", "連江縣 (南竿)", 26.1510, 119.9270),
)

data class Weather(val temp: Double, val humidity: Int)

fun parseWeather(json: String): Weather {
    val main = JSONObject(json).getJSONObject("main")
    return Weather(main.getDouble("temp"), main.getInt("humidity"))
}

/** 會阻塞，須在 IO 執行緒呼叫。 */
fun fetchWeather(city: City): Weather {
    val url = URL(
        "https://api.openweathermap.org/data/2.5/weather" +
            "?lat=${city.lat}&lon=${city.lon}&units=metric&appid=${BuildConfig.OPENWEATHER_API_KEY}"
    )
    val conn = url.openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    try {
        val code = conn.responseCode
        if (code == 401) throw IOException("API key is invalid or not activated yet (401)")
        if (code != 200) throw IOException("Failed to get data. Code: $code")
        return parseWeather(conn.inputStream.bufferedReader().use { it.readText() })
    } finally {
        conn.disconnect()
    }
}
