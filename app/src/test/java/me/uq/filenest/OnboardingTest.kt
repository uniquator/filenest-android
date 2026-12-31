package me.uq.filenest

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {

    @Test
    fun testGetTimeOfDayGreetingReturnsValidGreeting() {
        val greeting = getTimeOfDayGreeting()
        assertNotNull(greeting)
        assertTrue(
            greeting == "Good Morning" ||
            greeting == "Good Afternoon" ||
            greeting == "Good Evening" ||
            greeting == "Good Night"
        )
    }
}
