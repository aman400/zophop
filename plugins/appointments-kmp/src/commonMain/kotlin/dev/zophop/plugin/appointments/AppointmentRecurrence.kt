package dev.zophop.plugin.appointments

/**
 * Pure-KMP calendar rollover helper for recurring appointments using Howard Hinnant's
 * proleptic Gregorian civil-date conversion (zero JVM/Android platform dependencies).
 */
object AppointmentRecurrence {
    private const val MS_PER_DAY = 86_400_000L

    data class OccurrenceWindow(
        val startAtMs: Long,
        val endAtMs: Long,
        val reminderAtMs: Long,
    )

    fun computeReminderAtMs(
        startAtMs: Long,
        reminderOffsetMinutes: Int,
    ): Long =
        if (reminderOffsetMinutes < 0) {
            0L
        } else {
            startAtMs - reminderOffsetMinutes * 60_000L
        }

    /**
     * Computes the next occurrence window after [startAtMs] for [rule].
     * Returns `null` when [rule] is `NONE` or the next occurrence exceeds [recurrenceEndAtMs].
     */
    fun computeNextOccurrence(
        startAtMs: Long,
        endAtMs: Long,
        reminderOffsetMinutes: Int,
        rule: String,
        recurrenceEndAtMs: Long = 0L,
    ): OccurrenceWindow? {
        val normalized = rule.trim().uppercase()
        val durationMs = if (endAtMs > startAtMs) endAtMs - startAtMs else 0L
        val nextStartMs =
            when (normalized) {
                AppointmentRecurrenceRule.DAILY -> startAtMs + MS_PER_DAY
                AppointmentRecurrenceRule.WEEKLY -> startAtMs + 7L * MS_PER_DAY
                AppointmentRecurrenceRule.MONTHLY -> addMonthsUtc(startAtMs, 1)
                AppointmentRecurrenceRule.YEARLY -> addYearsUtc(startAtMs, 1)
                else -> return null
            }
        if (recurrenceEndAtMs > 0L && nextStartMs > recurrenceEndAtMs) {
            return null
        }
        val nextEndMs = if (durationMs > 0L) nextStartMs + durationMs else 0L
        return OccurrenceWindow(
            startAtMs = nextStartMs,
            endAtMs = nextEndMs,
            reminderAtMs = computeReminderAtMs(nextStartMs, reminderOffsetMinutes),
        )
    }

    private fun addMonthsUtc(
        epochMs: Long,
        monthsToAdd: Int,
    ): Long {
        val days = floorDiv(epochMs, MS_PER_DAY)
        val timeOfDayMs = epochMs - days * MS_PER_DAY
        val (year, month, day) = civilFromDays(days)
        val totalMonths = (year * 12L) + (month - 1) + monthsToAdd
        val newYear = floorDiv(totalMonths, 12L)
        val newMonth = (totalMonths - newYear * 12L).toInt() + 1
        val maxDay = daysInMonth(newYear, newMonth)
        val clampedDay = day.coerceAtMost(maxDay)
        val newDays = daysFromCivil(newYear, newMonth, clampedDay)
        return newDays * MS_PER_DAY + timeOfDayMs
    }

    private fun addYearsUtc(
        epochMs: Long,
        yearsToAdd: Int,
    ): Long {
        val days = floorDiv(epochMs, MS_PER_DAY)
        val timeOfDayMs = epochMs - days * MS_PER_DAY
        val (year, month, day) = civilFromDays(days)
        val newYear = year + yearsToAdd
        val maxDay = daysInMonth(newYear, month)
        val clampedDay = day.coerceAtMost(maxDay)
        val newDays = daysFromCivil(newYear, month, clampedDay)
        return newDays * MS_PER_DAY + timeOfDayMs
    }

    private fun isLeapYear(year: Long): Boolean =
        (year % 4L == 0L && year % 100L != 0L) || (year % 400L == 0L)

    private fun daysInMonth(
        year: Long,
        month: Int,
    ): Int =
        when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if (isLeapYear(year)) 29 else 28
            else -> 30
        }

    private fun floorDiv(
        a: Long,
        b: Long,
    ): Long {
        val q = a / b
        return if ((a xor b) < 0L && q * b != a) q - 1L else q
    }

    private data class CivilDate(
        val year: Long,
        val month: Int,
        val day: Int,
    )

    private fun daysFromCivil(
        year: Long,
        month: Int,
        day: Int,
    ): Long {
        val y = if (month <= 2) year - 1L else year
        val era = if (y >= 0L) y / 400L else (y - 399L) / 400L
        val yoe = y - era * 400L
        val mp = month + if (month > 2) -3 else 9
        val doy = (153L * mp + 2L) / 5L + day - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146_097L + doe - 719_468L
    }

    private fun civilFromDays(zInput: Long): CivilDate {
        val z = zInput + 719_468L
        val era = if (z >= 0L) z / 146_097L else (z - 146_096L) / 146_097L
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1460L + doe / 36_524L - doe / 146_096L) / 365L
        val y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = mp + if (mp < 10L) 3L else -9L
        val finalYear = y + if (m <= 2L) 1L else 0L
        return CivilDate(finalYear, m.toInt(), d.toInt())
    }
}
