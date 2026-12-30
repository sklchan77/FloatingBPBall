package com.example.floatingbpball

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

object AstronomyUtils {

    private const val SYNODIC_MONTH_DAYS = 29.530588853
    // Known astronomical New Moon epoch: 2000-01-06 18:14:00 UTC
    private const val NEW_MOON_EPOCH_MS = 947182440000L
    private const val MS_PER_DAY = 86400000.0

    data class SunCoords(
        val sx: Double,
        val sy: Double,
        val sz: Double,
        val subsolarLonRad: Double
    )

    private val utcCalendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))

    @Synchronized
    fun computeSunCoords(nowMs: Long = System.currentTimeMillis()): SunCoords {
        utcCalendar.timeInMillis = nowMs
        val doy = utcCalendar.get(Calendar.DAY_OF_YEAR)
        val hour = utcCalendar.get(Calendar.HOUR_OF_DAY)
        val minute = utcCalendar.get(Calendar.MINUTE)
        val second = utcCalendar.get(Calendar.SECOND)
        val millis = utcCalendar.get(Calendar.MILLISECOND)

        val utcHours = hour + minute / 60.0 + second / 3600.0 + millis / 3600000.0
        val dayFrac = (doy - 1.0) + utcHours / 24.0

        val gamma = 2.0 * Math.PI * (dayFrac + 10.0) / 365.2422
        val declRad = Math.toRadians(-23.44 * cos(gamma))

        val subsolarLonDeg = (12.0 - utcHours) * 15.0
        val subsolarLonRad = Math.toRadians(subsolarLonDeg)

        val cosD = cos(declRad)
        return SunCoords(
            sx = cosD * cos(subsolarLonRad),
            sy = cosD * sin(subsolarLonRad),
            sz = sin(declRad),
            subsolarLonRad = subsolarLonRad
        )
    }

    /**
     * Real-time lunar phase from 0.0 to 1.0:
     * 0.00 = New Moon, 0.25 = First Quarter, 0.50 = Full Moon, 0.75 = Last Quarter
     */
    fun lunarPhase(nowMs: Long = System.currentTimeMillis()): Double {
        val daysSinceEpoch = (nowMs - NEW_MOON_EPOCH_MS) / MS_PER_DAY
        val cycles = daysSinceEpoch / SYNODIC_MONTH_DAYS
        val frac = cycles - floor(cycles)
        return if (frac < 0.0) frac + 1.0 else frac
    }

    /**
     * Center longitude of the device's current timezone (e.g. UTC+8 -> +120 deg E).
     */
    fun localTimezoneLongitudeRad(nowMs: Long = System.currentTimeMillis()): Double {
        val offsetHours = TimeZone.getDefault().getOffset(nowMs) / 3600000.0
        return Math.toRadians(offsetHours * 15.0)
    }
}
