package me.uq.filenest

import java.time.DayOfWeek
import java.time.LocalDateTime

object GreetingUtils {
    /**
     * Dynamically calculates compact greeting string based on local day and time rules:
     * - Weekday Early Morning (5:00 AM – 8:59 AM): "Rise and shine!"
     * - Weekday Morning (9:00 AM – 11:59 AM): "Had your coffee?"
     * - Weekday Afternoon (12:00 PM – 4:59 PM): "It's a tough day"
     * - Weekday Evening (5:00 PM – 8:59 PM): "Winding down yet?"
     * - Late Night / Any Day (9:00 PM – 4:59 AM): "Burning midnight oil?"
     * - Friday Afternoon/Evening (12:00 PM – 8:59 PM): "Almost the weekend!"
     * - Weekend Morning/Afternoon (Sat–Sun, 5:00 AM – 4:59 PM): "Happy weekend vibes!"
     * - Sunday Evening (5:00 PM – 8:59 PM): "Ready for Monday?"
     */
    fun getGreetingText(dateTime: LocalDateTime = LocalDateTime.now()): String {
        val hour = dateTime.hour
        val day = dateTime.dayOfWeek

        // Late Night / Any Day (9:00 PM – 4:59 AM)
        if (hour >= 21 || hour < 5) {
            return "Burning midnight oil?"
        }

        // Friday Afternoon/Evening (12:00 PM – 8:59 PM)
        if (day == DayOfWeek.FRIDAY && hour in 12..20) {
            return "Almost the weekend!"
        }

        // Sunday Evening (5:00 PM – 8:59 PM)
        if (day == DayOfWeek.SUNDAY && hour in 17..20) {
            return "Ready for Monday?"
        }

        // Weekend Morning/Afternoon (Sat–Sun, 5:00 AM – 4:59 PM / Sat Evening)
        if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
            return "Happy weekend vibes!"
        }

        // Weekday rules (Mon - Fri)
        return when (hour) {
            in 5..8 -> "Rise and shine!"
            in 9..11 -> "Had your coffee?"
            in 12..16 -> "It's a tough day"
            in 17..20 -> "Winding down yet?"
            else -> "Burning midnight oil?"
        }
    }
}
