package me.uq.filenest

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log

object DocumentScannerManager {

    private const val TAG = "DocumentScanner"
    const val PREFS_NAME = "filenest_prefs"
    const val KEY_INTERNET_VERIFIED = "scanner_internet_verified_once"
    const val KEY_LAUNCH_COUNT = "scanner_total_launches"

    fun isNetworkAvailable(context: Context): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val activeNetwork = connectivityManager.getNetworkCapabilities(network) ?: return false
        return activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /**
     * Checks if scanner can proceed (internet verified at least once, or currently online).
     * If online and not previously verified, marks verified = true.
     * Returns true if scanning is allowed to proceed (offline mode active after 1st check).
     */
    fun canProceedWithScanner(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isVerified = prefs.getBoolean(KEY_INTERNET_VERIFIED, false)

        if (isVerified) {
            Log.d(TAG, "Scanner internet previously verified. Allowing offline scanner execution.")
            return true
        }

        val online = isNetworkAvailable(context)
        if (online) {
            prefs.edit().putBoolean(KEY_INTERNET_VERIFIED, true).apply()
            Log.d(TAG, "First-time internet check passed. Unlocked offline scanner access.")
            return true
        }

        Log.w(TAG, "Scanner requires initial internet verification once to download Google Play Services ML Kit module.")
        return false
    }

    fun logScannerOpened(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val count = prefs.getInt(KEY_LAUNCH_COUNT, 0) + 1
        prefs.edit().putInt(KEY_LAUNCH_COUNT, count).apply()
        Log.i(TAG, "[SCANNER LAUNCHED] Google ML Kit Document Scanner opened successfully. Total launches: $count")
    }

    fun logScannerError(e: Throwable) {
        Log.e(TAG, "[SCANNER ERROR] Failed to launch Google ML Kit Document Scanner: ${e.message}", e)
    }
}
