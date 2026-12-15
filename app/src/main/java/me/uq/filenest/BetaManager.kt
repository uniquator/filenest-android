package me.uq.filenest

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.security.MessageDigest

data class BetaUser(
    val email: String, // SHA-256 hash string
    val status: String // "pro", "normal", "developer"
)

sealed class BetaVerificationResult {
    data class Success(val email: String, val status: String) : BetaVerificationResult()
    object NotABetaUser : BetaVerificationResult()
    data class Error(val message: String) : BetaVerificationResult()
}

object BetaManager {
    private const val PREFS_NAME = "filenest_prefs"
    private const val KEY_IS_BETA_TESTER = "is_beta_tester"
    private const val KEY_BETA_USER_EMAIL = "beta_user_email"
    private const val KEY_BETA_USER_STATUS = "beta_user_status"
    private const val KEY_LAST_BETA_CHECK = "last_beta_check_timestamp"

    const val BETA_USERS_URL = "https://uniquator.github.io/filenest/betausers.json"
    const val TWO_DAYS_MS = 2 * 24 * 60 * 60 * 1000L

    fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(input.trim().lowercase().toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun parseBetaUsersJson(jsonString: String): List<BetaUser> {
        val list = mutableListOf<BetaUser>()
        try {
            val pattern1 = """"email"\s*:\s*"([^"]+)"\s*,\s*"status"\s*:\s*"([^"]+)"""".toRegex()
            val pattern2 = """"status"\s*:\s*"([^"]+)"\s*,\s*"email"\s*:\s*"([^"]+)"""".toRegex()

            pattern1.findAll(jsonString).forEach { matchResult ->
                val emailHash = matchResult.groupValues[1]
                val status = matchResult.groupValues[2]
                list.add(BetaUser(email = emailHash.lowercase(), status = status))
            }

            pattern2.findAll(jsonString).forEach { matchResult ->
                val status = matchResult.groupValues[1]
                val emailHash = matchResult.groupValues[2]
                list.add(BetaUser(email = emailHash.lowercase(), status = status))
            }

            if (list.isEmpty()) {
                val jsonArray = JSONArray(jsonString)
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val emailHash = obj.optString("email", "")
                    val status = obj.optString("status", "")
                    if (emailHash.isNotEmpty()) {
                        list.add(BetaUser(email = emailHash.lowercase(), status = status))
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list.distinctBy { it.email }
    }

    suspend fun verifyBetaUser(userEmail: String): BetaVerificationResult = withContext(Dispatchers.IO) {
        try {
            val hashedInput = sha256Hex(userEmail)
            val client = OkHttpClient()
            val request = Request.Builder().url(BETA_USERS_URL).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext BetaVerificationResult.Error("Server error: ${response.code}")
                }
                val jsonText = response.body?.string() ?: return@withContext BetaVerificationResult.Error("Empty response")
                val betaUsers = parseBetaUsersJson(jsonText)
                val match = betaUsers.firstOrNull { it.email.equals(hashedInput, ignoreCase = true) }
                if (match != null) {
                    BetaVerificationResult.Success(
                        email = userEmail.trim().lowercase(),
                        status = match.status
                    )
                } else {
                    BetaVerificationResult.NotABetaUser
                }
            }
        } catch (e: Exception) {
            BetaVerificationResult.Error("Verification failed: ${e.localizedMessage ?: "Unknown error"}")
        }
    }

    fun isBetaTester(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_IS_BETA_TESTER, false)
    }

    fun getBetaStatus(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_BETA_USER_STATUS, null)
    }

    fun getBetaEmail(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_BETA_USER_EMAIL, null)
    }

    fun saveBetaInfo(context: Context, email: String, status: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_IS_BETA_TESTER, true)
            .putString(KEY_BETA_USER_EMAIL, email.trim().lowercase())
            .putString(KEY_BETA_USER_STATUS, status)
            .putLong(KEY_LAST_BETA_CHECK, System.currentTimeMillis())
            .apply()
    }

    fun clearBetaInfo(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_IS_BETA_TESTER, false)
            .remove(KEY_BETA_USER_EMAIL)
            .remove(KEY_BETA_USER_STATUS)
            .putLong(KEY_LAST_BETA_CHECK, System.currentTimeMillis())
            .apply()
    }

    fun shouldValidateBetaUser(context: Context): Boolean {
        if (!isBetaTester(context)) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong(KEY_LAST_BETA_CHECK, 0L)
        val currentTime = System.currentTimeMillis()
        return (currentTime - lastCheck) >= TWO_DAYS_MS
    }

    suspend fun validateBetaUserIfNeeded(context: Context) = withContext(Dispatchers.IO) {
        if (!shouldValidateBetaUser(context)) return@withContext
        val email = getBetaEmail(context) ?: return@withContext
        when (val result = verifyBetaUser(email)) {
            is BetaVerificationResult.Success -> {
                saveBetaInfo(context, email, result.status)
            }
            is BetaVerificationResult.NotABetaUser -> {
                clearBetaInfo(context)
            }
            is BetaVerificationResult.Error -> {
                // If temporary network failure during background re-validation, retain existing state
            }
        }
    }
}
