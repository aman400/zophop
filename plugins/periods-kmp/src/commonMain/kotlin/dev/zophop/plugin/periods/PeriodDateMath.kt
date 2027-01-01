package dev.zophop.plugin.periods

import kotlin.math.roundToInt

/**
 * Pure-KMP proleptic Gregorian calendar helper using Howard Hinnant's civil-date algorithms.
 * Zero JVM/Android platform dependencies so it works identically on Android, Desktop, and iOS.
 */
object PeriodDateMath {
    const val MS_PER_DAY = 86_400_000L
    const val SECONDS_PER_DAY = 86_400L

    data class CivilDate(
        val year: Int,
        val month: Int,
        val day: Int,
    ) {
        fun toEpochDay(): Long = daysFromCivil(year.toLong(), month, day)

        fun toIsoString(): String {
            val mm = month.toString().padStart(2, '0')
            val dd = day.toString().padStart(2, '0')
            return "$year-$mm-$dd"
        }

        fun formatShort(): String = "${monthAbbrev(month)} $day"

        fun formatMedium(): String = "${monthAbbrev(month)} $day, $year"
    }

    fun todayEpochDay(
        nowMs: Long = periodCurrentEpochMillis(),
        tzOffsetSeconds: Int = periodCurrentTimeZoneOffsetSeconds(),
    ): Long {
        val localMs = nowMs + tzOffsetSeconds * 1000L
        return floorDiv(localMs, MS_PER_DAY)
    }

    fun localTimeToEpochMs(
        epochDay: Long,
        hour: Int,
        minute: Int,
        tzOffsetSeconds: Int = periodCurrentTimeZoneOffsetSeconds(),
    ): Long {
        val clampedHour = hour.coerceIn(0, 23)
        val clampedMin = minute.coerceIn(0, 59)
        val localSeconds =
            epochDay * SECONDS_PER_DAY + clampedHour * 3600L + clampedMin * 60L
        return (localSeconds - tzOffsetSeconds) * 1000L
    }

    fun civilFromDays(epochDay: Long): CivilDate {
        val z = epochDay + 719_468L
        val era = floorDiv(z, 146_097L)
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
        var y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = if (mp < 10L) mp + 3L else mp - 9L
        if (m <= 2L) y += 1L
        return CivilDate(y.toInt(), m.toInt(), d.toInt())
    }

    fun daysFromCivil(
        year: Long,
        month: Int,
        day: Int,
    ): Long {
        val adjustedYear = if (month <= 2) year - 1L else year
        val era = floorDiv(adjustedYear, 400L)
        val yoe = adjustedYear - era * 400L
        val mp = month + if (month > 2) -3 else 9
        val doy = (153L * mp + 2L) / 5L + day - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146_097L + doe - 719_468L
    }

    fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

    fun daysInMonth(
        year: Int,
        month: Int,
    ): Int =
        when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if (isLeapYear(year)) 29 else 28
            else -> 30
        }

    /** Returns ISO day of week: 1 = Monday .. 7 = Sunday. */
    fun dayOfWeek(epochDay: Long): Int {
        // 1970-01-01 (epochDay 0) was Thursday (4)
        val mod = ((epochDay + 3L) % 7L + 7L) % 7L
        return mod.toInt() + 1
    }

    /**
     * Generates a Sunday-first 6-row or 5-row calendar grid of epoch days for [year]/[month].
     * Leading/trailing blank cells are `null`.
     */
    fun monthGridDays(
        year: Int,
        month: Int,
    ): List<Long?> {
        val firstDay = daysFromCivil(year.toLong(), month, 1)
        val count = daysInMonth(year, month)
        // Convert ISO (Mon=1..Sun=7) to Sunday-first index (Sun=0..Sat=6)
        val leadingBlanks = dayOfWeek(firstDay) % 7
        val cells = ArrayList<Long?>(leadingBlanks + count + 6)
        repeat(leadingBlanks) { cells.add(null) }
        for (d in 0 until count) {
            cells.add(firstDay + d)
        }
        while (cells.size % 7 != 0) {
            cells.add(null)
        }
        return cells
    }

    fun addMonths(
        year: Int,
        month: Int,
        delta: Int,
    ): Pair<Int, Int> {
        val total = year * 12 + (month - 1) + delta
        val newYear = floorDiv(total.toLong(), 12L).toInt()
        val newMonth = (total - newYear * 12) + 1
        return newYear to newMonth
    }

    fun monthName(month: Int): String =
        when (month) {
            1 -> "January"
            2 -> "February"
            3 -> "March"
            4 -> "April"
            5 -> "May"
            6 -> "June"
            7 -> "July"
            8 -> "August"
            9 -> "September"
            10 -> "October"
            11 -> "November"
            12 -> "December"
            else -> ""
        }

    fun monthAbbrev(month: Int): String =
        when (month) {
            1 -> "Jan"
            2 -> "Feb"
            3 -> "Mar"
            4 -> "Apr"
            5 -> "May"
            6 -> "Jun"
            7 -> "Jul"
            8 -> "Aug"
            9 -> "Sep"
            10 -> "Oct"
            11 -> "Nov"
            12 -> "Dec"
            else -> ""
        }

    fun celsiusToFahrenheit(celsius: Double): Double =
        ((celsius * 9.0 / 5.0 + 32.0) * 100.0).roundToInt() / 100.0

    fun fahrenheitToCelsius(fahrenheit: Double): Double =
        (((fahrenheit - 32.0) * 5.0 / 9.0) * 100.0).roundToInt() / 100.0

    fun formatTemperature(
        celsius: Double,
        unit: String,
    ): String {
        val value = if (unit == BbtUnit.FAHRENHEIT) celsiusToFahrenheit(celsius) else celsius
        val rounded = (value * 100.0).roundToInt() / 100.0
        val suffix = if (unit == BbtUnit.FAHRENHEIT) "°F" else "°C"
        val whole = rounded.toInt()
        val frac = ((rounded - whole) * 100.0).roundToInt().toString().padStart(2, '0')
        return "$whole.$frac$suffix"
    }

    private fun floorDiv(
        a: Long,
        b: Long,
    ): Long {
        var q = a / b
        if ((a xor b) < 0L && q * b != a) q -= 1L
        return q
    }
}
