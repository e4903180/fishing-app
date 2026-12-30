package fishapp.android

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import fishapp.core.spot.CwaTides
import fishapp.core.spot.OpenMeteo
import fishapp.core.spot.Spot
import fishapp.core.spot.SpotCatalog
import fishapp.core.spot.SpotForecast
import fishapp.core.spot.UserSpots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Files and network for the fishing-spot screens. Every rule lives in core (fishapp.core.spot). */
class SpotStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val prefs = context.getSharedPreferences("spots", Context.MODE_PRIVATE)

    fun catalog(): SpotCatalog =
        SpotCatalog.parse(context.assets.open("spots-north-tw.json").bufferedReader().use { it.readText() })

    fun userSpots(): UserSpots = prefs.getString("user", null)?.let { json.decodeFromString<UserSpots>(it) } ?: UserSpots()

    fun save(u: UserSpots) = prefs.edit().putString("user", json.encodeToString(u)).apply()

    var cwaKey: String
        get() = prefs.getString("cwaKey", "")!!
        set(v) = prefs.edit().putString("cwaKey", v.trim()).apply()

    /** The last forecast that arrived, whatever its age. SpotAnalyzer decides whether it is too old. */
    suspend fun cached(spot: Spot): SpotForecast? = withContext(Dispatchers.IO) {
        try {
            json.decodeFromString<SpotForecast>(cacheFile(spot).readFully().decodeToString())
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /**
     * Fetches both sources. If one fails, the other is still shown and the missing half is judged unknown.
     * Sends only the spot's coordinates, never the phone's location.
     */
    suspend fun refresh(spot: Spot): SpotForecast = coroutineScope {
        val problems = java.util.Collections.synchronizedList(mutableListOf<String>())
        suspend fun fetch(label: String, url: String): String? = withContext(Dispatchers.IO) {
            try {
                get(url)
            } catch (e: IOException) {
                // The URL can hold the CWA key, so it is never logged or shown.
                Log.w("SpotStore", "$label failed: ${e.javaClass.simpleName}")
                problems += "$label：連不上資料來源"
                null
            }
        }
        val marine = async { fetch("海象", OpenMeteo.marineUrl(spot.lat, spot.lon)) }
        val weather = async { fetch("天氣", OpenMeteo.weatherUrl(spot.lat, spot.lon)) }
        val key = cwaKey
        val tide = async {
            if (key.isBlank() || spot.district.isBlank()) null
            else fetch("氣象署潮汐", CwaTides.url(key, spot.district))?.let { CwaTides.parse(it, spot.district) }
                ?.also { if (it.isEmpty()) problems += "氣象署潮汐：沒有拿到這一區的資料，改用模型估算" }
        }
        val marineBody = marine.await()
        val weatherBody = weather.await()
        val tides = tide.await().orEmpty()
        val merged = OpenMeteo.merge(marineBody, weatherBody, System.currentTimeMillis() / 1000, problems.toList()).copy(officialTides = tides)
        // Do not replace a usable cache with an empty answer.
        if (merged.hours.isNotEmpty()) withContext(Dispatchers.IO) { write(cacheFile(spot), json.encodeToString(merged)) }
        merged
    }

    private fun cacheFile(spot: Spot): AtomicFile {
        // Coordinates are part of the name, so an edited spot never shows another place's sea.
        val dir = File(context.cacheDir, "spots").apply { mkdirs() }
        return AtomicFile(File(dir, "${spot.id}_${spot.lat}_${spot.lon}.json"))
    }

    private fun write(file: AtomicFile, text: String) {
        try {
            val out = file.startWrite()
            try {
                out.write(text.toByteArray())
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (e: IOException) {
            Log.w("SpotStore", "cache write failed", e)
        }
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            val code = conn.responseCode
            // 400 carries Open-Meteo's reason in the body.
            val stream = if (code == 200) conn.inputStream else if (code == 400) conn.errorStream else null
            return stream?.bufferedReader()?.use { it.readText() } ?: throw IOException("HTTP $code")
        } finally {
            conn.disconnect()
        }
    }
}
