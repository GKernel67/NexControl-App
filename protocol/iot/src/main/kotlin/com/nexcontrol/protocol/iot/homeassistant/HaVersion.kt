/*
 * Derived from Home Assistant Companion for Android (https://github.com/home-assistant/android),
 * commit 21168025248b0efc51e6bb4e285208a53f03ed46,
 * common/src/main/kotlin/io/homeassistant/companion/android/common/data/HomeAssistantVersion.kt
 * Licensed under the Apache License, Version 2.0 (docs/licenses/HomeAssistant-Android-Apache-2.0.txt).
 * Modified by NexControl: renamed, Kotlin Regex instead of java.util.regex, toString().
 */
package com.nexcontrol.protocol.iot.homeassistant

/** A Home Assistant Core release such as `2024.7.2`; used to gate features by server version. */
data class HaVersion(val year: Int, val month: Int, val release: Int) {

    fun isAtLeast(minYear: Int, minMonth: Int, minRelease: Int = 0): Boolean =
        year > minYear || (year == minYear && (month > minMonth || (month == minMonth && release >= minRelease)))

    override fun toString() = "$year.$month.$release"

    companion object {
        private val VERSION_PATTERN = Regex("([0-9]{4})\\.([0-9]{1,2})\\.([0-9]{1,2}).*")

        fun fromString(versionString: String): HaVersion? {
            val match = VERSION_PATTERN.matchEntire(versionString) ?: return null
            val (year, month, release) = match.destructured
            return HaVersion(year.toInt(), month.toInt(), release.toInt())
        }
    }
}
