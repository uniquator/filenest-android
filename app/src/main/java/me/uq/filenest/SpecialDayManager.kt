package me.uq.filenest

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.*

object SpecialDayManager {
    private const val PREFS_NAME = "special_day_prefs"
    private const val KEY_JSON_DATA = "json_data"
    private const val KEY_LAST_FETCH = "last_fetch_time"
    private const val JSON_URL = "https://uniquator.github.io/public/features/wdit.json"
    private const val REFRESH_INTERVAL = 5 * 60 * 60 * 1000L // 5 hours in ms

    suspend fun getTodaySpecialDay(context: Context): SpecialDay? = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastFetch = prefs.getLong(KEY_LAST_FETCH, 0L)
        val currentTime = System.currentTimeMillis()

        var jsonData = prefs.getString(KEY_JSON_DATA, null)

        if (jsonData == null || (currentTime - lastFetch) >= REFRESH_INTERVAL) {
            val freshData = fetchJson()
            if (freshData != null) {
                jsonData = freshData
                prefs.edit()
                    .putString(KEY_JSON_DATA, freshData)
                    .putLong(KEY_LAST_FETCH, currentTime)
                    .apply()
            }
        }

        if (jsonData != null) {
            val day = parseAndFilterToday(jsonData)
            if (day == null && isInvalidJson(jsonData)) {
                try {
                    prefs.edit().remove(KEY_JSON_DATA).remove(KEY_LAST_FETCH).apply()
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            day
        } else {
            null
        }
    }

    private fun isInvalidJson(json: String): Boolean {
        return try {
            JSONArray(json)
            false
        } catch (e: Exception) {
            true
        }
    }

    private fun fetchJson(): String? {
        return try {
            val client = OkHttpClient()
            val request = Request.Builder().url(JSON_URL).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        } catch (e: Exception) {
            null
        }
    }

    internal fun parseAndFilterToday(json: String, locale: Locale = Locale.getDefault()): SpecialDay? {
        try {
            val array = JSONArray(json)
            val sdf = SimpleDateFormat("dd/MM", Locale.getDefault())
            val todayStr = sdf.format(Date())
            val userCountry = locale.country.uppercase()

            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val date = obj.optString("date", "")
                if (date == todayStr) {
                    val country = if (obj.has("country") && !obj.isNull("country")) obj.optString("country", "").trim() else null
                    
                    // Match if item has no specific country OR country matches user's device setting
                    val matchesCountry = country.isNullOrEmpty() || country.equals(userCountry, ignoreCase = true)
                    
                    if (matchesCountry) {
                        return SpecialDay(
                            name = obj.optString("name", ""),
                            date = date,
                            description = obj.optString("description", ""),
                            link = obj.optString("link", ""),
                            country = country
                        )
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }
}
