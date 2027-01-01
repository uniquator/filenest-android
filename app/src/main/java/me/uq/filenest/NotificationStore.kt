package me.uq.filenest

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class StoredNotification(
    val id: String,
    val title: String,
    val body: String,
    val timestamp: Long,
    val isRead: Boolean = false
)

object NotificationStore {
    private const val PREFS_NAME = "filenest_notifications_prefs"
    private const val KEY_NOTIFICATIONS = "stored_notifications"
    private const val MAX_NOTIFICATIONS = 100

    fun getNotifications(context: Context): List<StoredNotification> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_NOTIFICATIONS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val list = mutableListOf<StoredNotification>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").ifEmpty { UUID.randomUUID().toString() }
                val title = obj.optString("title", "Filenest Notification")
                val body = obj.optString("body", "")
                val timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                val isRead = obj.optBoolean("isRead", false)
                if (body.isNotEmpty() || title.isNotEmpty()) {
                    list.add(StoredNotification(id, title, body, timestamp, isRead))
                }
            }
            list.sortedByDescending { it.timestamp }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addNotification(
        context: Context,
        title: String,
        body: String,
        id: String? = null,
        timestamp: Long = System.currentTimeMillis()
    ) {
        val trimmedTitle = title.trim().ifEmpty { "Filenest Notification" }
        val trimmedBody = body.trim()
        if (trimmedBody.isEmpty() && trimmedTitle == "Filenest Notification") return

        val existing = getNotifications(context).toMutableList()
        val entryId = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()

        // Deduplicate by explicit message ID (e.g. google.message_id)
        if (!id.isNullOrBlank() && existing.any { it.id == id }) {
            return
        }

        existing.add(
            0,
            StoredNotification(
                id = entryId,
                title = trimmedTitle,
                body = trimmedBody,
                timestamp = timestamp,
                isRead = false
            )
        )

        saveNotifications(context, existing.take(MAX_NOTIFICATIONS))
    }

    fun captureFromIntent(context: Context, intent: Intent?) {
        val extras = intent?.extras ?: return
        val messageId = extras.getString("google.message_id")
            ?: extras.getString("message_id")

        val title = extras.getString("gcm.notification.title")
            ?: extras.getString("title")
            ?: extras.getString("gcm.notification.title_loc_key")

        val body = extras.getString("gcm.notification.body")
            ?: extras.getString("body")
            ?: extras.getString("message")

        if (messageId != null && (!title.isNullOrBlank() || !body.isNullOrBlank())) {
            addNotification(
                context = context,
                title = title ?: "Filenest Notification",
                body = body ?: "",
                id = messageId
            )
        }
    }

    fun deleteNotification(context: Context, id: String) {
        val updated = getNotifications(context).filterNot { it.id == id }
        saveNotifications(context, updated)
    }

    fun markAllRead(context: Context) {
        val updated = getNotifications(context).map { it.copy(isRead = true) }
        saveNotifications(context, updated)
    }

    fun clearAll(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_NOTIFICATIONS).apply()
    }

    private fun saveNotifications(context: Context, items: List<StoredNotification>) {
        val array = JSONArray()
        items.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("body", item.body)
                put("timestamp", item.timestamp)
                put("isRead", item.isRead)
            }
            array.put(obj)
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_NOTIFICATIONS, array.toString()).apply()
    }
}
