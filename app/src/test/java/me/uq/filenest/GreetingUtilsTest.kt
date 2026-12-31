package me.uq.filenest

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class GreetingUtilsTest {

    private fun dateTimeOf(dayOfWeek: DayOfWeek, hour: Int, minute: Int = 0): LocalDateTime {
        // Find next occurrence of target DayOfWeek starting from a fixed Monday
        var date = LocalDate.of(2026, 1, 5) // Mon Jan 5, 2026
        while (date.dayOfWeek != dayOfWeek) {
            date = date.plusDays(1)
        }
        return LocalDateTime.of(date, LocalTime.of(hour, minute))
    }

    @Test
    fun testLateNightGreetingAnyDay() {
        // 9:00 PM (21:00) and 3:00 AM (03:00) across weekdays and weekends
        assertEquals("Burning midnight oil?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.MONDAY, 21)))
        assertEquals("Burning midnight oil?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.FRIDAY, 22)))
        assertEquals("Burning midnight oil?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.SATURDAY, 2)))
        assertEquals("Burning midnight oil?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.SUNDAY, 4, 59)))
    }

    @Test
    fun testWeekdayEarlyMorning() {
        // 5:00 AM to 8:59 AM
        assertEquals("Rise and shine!", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.MONDAY, 5)))
        assertEquals("Rise and shine!", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.WEDNESDAY, 8, 59)))
    }

    @Test
    fun testWeekdayMorning() {
        // 9:00 AM to 11:59 AM
        assertEquals("Had your coffee?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.TUESDAY, 9)))
        assertEquals("Had your coffee?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.THURSDAY, 11, 59)))
    }

    @Test
    fun testWeekdayAfternoon() {
        // 12:00 PM to 4:59 PM (Mon-Thu)
        assertEquals("It's a tough day", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.MONDAY, 12)))
        assertEquals("It's a tough day", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.THURSDAY, 16, 59)))
    }

    @Test
    fun testWeekdayEvening() {
        // 5:00 PM to 8:59 PM (Mon-Thu)
        assertEquals("Winding down yet?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.WEDNESDAY, 17)))
        assertEquals("Winding down yet?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.THURSDAY, 20, 59)))
    }

    @Test
    fun testFridayAfternoonEvening() {
        // 12:00 PM to 8:59 PM on Friday
        assertEquals("Almost the weekend!", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.FRIDAY, 12)))
        assertEquals("Almost the weekend!", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.FRIDAY, 20, 59)))
    }

    @Test
    fun testWeekendMorningAfternoon() {
        // Saturday 5:00 AM to 8:59 PM and Sunday 5:00 AM to 4:59 PM
        assertEquals("Happy weekend vibes!", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.SATURDAY, 7)))
        assertEquals("Happy weekend vibes!", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.SUNDAY, 14)))
    }

    @Test
    fun testSundayEvening() {
        // Sunday 5:00 PM to 8:59 PM
        assertEquals("Ready for Monday?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.SUNDAY, 17)))
        assertEquals("Ready for Monday?", GreetingUtils.getGreetingText(dateTimeOf(DayOfWeek.SUNDAY, 20, 59)))
    }
}
