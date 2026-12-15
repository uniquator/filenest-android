package me.uq.filenest

import java.util.Locale

enum class UserRegion {
    EU,
    US,
    OTHER
}

object RegionUtils {

    val EU_COUNTRY_CODES = setOf(
        "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR",
        "DE", "GR", "HU", "IE", "IT", "LV", "LT", "LU", "MT", "NL",
        "PL", "PT", "RO", "SK", "SI", "ES", "SE"
    )

    val US_STATES = listOf(
        "Alabama", "Alaska", "Arizona", "Arkansas", "California", "Colorado",
        "Connecticut", "Delaware", "District of Columbia", "Florida", "Georgia",
        "Hawaii", "Idaho", "Illinois", "Indiana", "Iowa", "Kansas", "Kentucky",
        "Louisiana", "Maine", "Maryland", "Massachusetts", "Michigan",
        "Minnesota", "Mississippi", "Missouri", "Montana", "Nebraska",
        "Nevada", "New Hampshire", "New Jersey", "New Mexico", "New York",
        "North Carolina", "North Dakota", "Ohio", "Oklahoma", "Oregon",
        "Pennsylvania", "Rhode Island", "South Carolina", "South Dakota",
        "Tennessee", "Texas", "Utah", "Vermont", "Virginia", "Washington",
        "West Virginia", "Wisconsin", "Wyoming"
    )

    fun detectUserRegion(locale: Locale = Locale.getDefault()): UserRegion {
        val country = locale.country.uppercase()
        return when {
            country in EU_COUNTRY_CODES -> UserRegion.EU
            country == "US" -> UserRegion.US
            else -> UserRegion.OTHER
        }
    }

    fun getPrivacyPolicyUrl(locale: Locale = Locale.getDefault(), isDarkMode: Boolean = false): String {
        val baseUrl = "https://uniquator.github.io/public/policies/filenest"
        return if (isDarkMode) "$baseUrl?dark=1" else baseUrl
    }

    fun isCalifornia(state: String?): Boolean {
        return state.equals("California", ignoreCase = true)
    }
}
