package com.example.floatingbpball

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.*

/**
 * Pure-math astronomical ephemeris (Jean Meeus compact algorithms, zero dependencies).
 * Provides real-time Earth-fixed subsolar & sublunar coordinates, exact lunar phase,
 * Keplerian heliocentric planet positions (Mercury..Saturn), and Solar Day / Golden Hour bands.
 */
object AstronomyUtils {

    data class CelestialCoords(
        val sx: Double,
        val sy: Double,
        val sz: Double,
        val subLatRad: Double,
        val subLonRad: Double
    )

    data class EphemerisSnapshot(
        val sun: CelestialCoords,
        val moon: CelestialCoords,
        val lunarPhase: Double
    )

    data class PlanetPosition(
        val name: String,
        val lonRad: Double,
        val orbitIndex: Int,
        val isOuter: Boolean
    )

    data class SolarDaySchedule(
        val solarNoonHours: Double,
        val blueDawnHours: Double,
        val sunriseHours: Double,
        val goldenEndAmHours: Double,
        val goldenStartPmHours: Double,
        val sunsetHours: Double,
        val blueDuskHours: Double,
        val currentLocalHours: Double,
        val currentSunAltDeg: Double,
        val declinationDeg: Double,
        val observerLatDeg: Double
    )

    private fun normDeg(deg: Double): Double {
        val m = deg % 360.0
        return if (m < 0.0) m + 360.0 else m
    }

    private fun normHours(h: Double): Double {
        val m = h % 24.0
        return if (m < 0.0) m + 24.0 else m
    }

    private fun wrapSignedRad(rad: Double): Double {
        var r = rad
        while (r > Math.PI) r -= 2.0 * Math.PI
        while (r < -Math.PI) r += 2.0 * Math.PI
        return r
    }

    fun computeEphemeris(nowMs: Long = System.currentTimeMillis()): EphemerisSnapshot {
        val jd = nowMs / 86400000.0 + 2440587.5
        val d = jd - 2451545.0
        val t = d / 36525.0

        val gmst = normDeg(280.46061837 + 360.98564736629 * d + 0.000387933 * t * t)
        val eps = Math.toRadians(23.439291 - 0.0130042 * t)
        val sinEps = sin(eps)
        val cosEps = cos(eps)

        // Sun (~0.01 deg accuracy, includes Equation of Time)
        val l0 = normDeg(280.46646 + 36000.76983 * t)
        val mSun = Math.toRadians(normDeg(357.52911 + 35999.05029 * t))
        val cSun = (1.914602 - 0.004817 * t) * sin(mSun) + 0.019993 * sin(2.0 * mSun)
        val sunLam = Math.toRadians(normDeg(l0 + cSun))

        val sinSunLam = sin(sunLam)
        val cosSunLam = cos(sunLam)
        val sunRaDeg = Math.toDegrees(atan2(cosEps * sinSunLam, cosSunLam))
        val sunDecRad = asin((sinEps * sinSunLam).coerceIn(-1.0, 1.0))
        val sunLonRad = wrapSignedRad(Math.toRadians(normDeg(sunRaDeg - gmst)))

        val cosSD = cos(sunDecRad)
        val sunCoords = CelestialCoords(
            sx = cosSD * cos(sunLonRad),
            sy = cosSD * sin(sunLonRad),
            sz = sin(sunDecRad),
            subLatRad = sunDecRad,
            subLonRad = sunLonRad
        )

        // Moon (compact Meeus Ch. 47)
        val lPrime = normDeg(218.3164477 + 481267.88123421 * t)
        val dMoon = Math.toRadians(normDeg(297.8501921 + 445267.1114034 * t))
        val mPrime = Math.toRadians(normDeg(134.9633964 + 477198.8675055 * t))
        val fMoon = Math.toRadians(normDeg(93.2720950 + 483202.0175233 * t))

        val dLam = (
            6.288774 * sin(mPrime) +
            1.274027 * sin(2.0 * dMoon - mPrime) +
            0.658314 * sin(2.0 * dMoon) +
            0.213618 * sin(2.0 * mPrime) -
            0.185116 * sin(mSun) -
            0.114332 * sin(2.0 * fMoon)
        )
        val dBeta = (
            5.128122 * sin(fMoon) +
            0.280602 * sin(mPrime + fMoon) +
            0.277693 * sin(mPrime - fMoon) +
            0.173237 * sin(2.0 * dMoon - fMoon)
        )

        val moonLam = Math.toRadians(normDeg(lPrime + dLam))
        val moonBeta = Math.toRadians(dBeta)

        val sinMB = sin(moonBeta)
        val cosMB = cos(moonBeta)
        val sinML = sin(moonLam)
        val cosML = cos(moonLam)

        val moonRaDeg = Math.toDegrees(atan2(sinML * cosEps - tan(moonBeta) * sinEps, cosML))
        val moonDecRad = asin((sinMB * cosEps + cosMB * sinEps * sinML).coerceIn(-1.0, 1.0))
        val moonLonRad = wrapSignedRad(Math.toRadians(normDeg(moonRaDeg - gmst)))

        val cosMD = cos(moonDecRad)
        val moonCoords = CelestialCoords(
            sx = cosMD * cos(moonLonRad),
            sy = cosMD * sin(moonLonRad),
            sz = sin(moonDecRad),
            subLatRad = moonDecRad,
            subLonRad = moonLonRad
        )

        val elongDeg = normDeg(Math.toDegrees(moonLam - sunLam))
        return EphemerisSnapshot(sun = sunCoords, moon = moonCoords, lunarPhase = elongDeg / 360.0)
    }

    fun computeSunCoords(nowMs: Long = System.currentTimeMillis()): CelestialCoords =
        computeEphemeris(nowMs).sun

    fun lunarPhase(nowMs: Long = System.currentTimeMillis()): Double =
        computeEphemeris(nowMs).lunarPhase

    fun localTimezoneLongitudeRad(nowMs: Long = System.currentTimeMillis()): Double {
        val offsetHours = TimeZone.getDefault().getOffset(nowMs) / 3600000.0
        return Math.toRadians(offsetHours * 15.0)
    }

    /**
     * Real-time Keplerian heliocentric longitudes for Mercury through Saturn (J2000 elements).
     */
    fun computePlanets(nowMs: Long = System.currentTimeMillis()): List<PlanetPosition> {
        val jd = nowMs / 86400000.0 + 2440587.5
        val t = (jd - 2451545.0) / 36525.0

        fun planetLon(l0: Double, rate: Double, e: Double, wBar: Double): Double {
            val l = normDeg(l0 + rate * t)
            val m = Math.toRadians(normDeg(l - wBar))
            val c = Math.toDegrees((2.0 * e - 0.25 * e * e * e) * sin(m) + 1.25 * e * e * sin(2.0 * m))
            return Math.toRadians(normDeg(l + c))
        }

        return listOf(
            PlanetPosition("Me", planetLon(252.2509, 149472.6746, 0.20563, 77.4561), 0, false),
            PlanetPosition("Ve", planetLon(181.9798,  58517.8157, 0.00677, 131.5637), 1, false),
            PlanetPosition("Ea", planetLon(100.4665,  35999.3729, 0.01671, 102.9373), 2, false),
            PlanetPosition("Ma", planetLon(355.4330,  19140.2993, 0.09340, 336.0602), 3, false),
            PlanetPosition("Ju", planetLon( 34.3515,   3034.9057, 0.04849,  14.3312), 4, true),
            PlanetPosition("Sa", planetLon( 50.0774,   1222.1138, 0.05551,  93.0572), 5, true)
        )
    }

    /**
     * Computes today's 24-hour Solar Day schedule (Blue Hour, Sunrise, Golden Hour, Noon, Sunset)
     * from the current astronomical solar declination + timezone offset (zero GPS permission required).
     */
    fun computeSolarDaySchedule(
        observerLatDeg: Double = 15.0,
        nowMs: Long = System.currentTimeMillis()
    ): SolarDaySchedule {
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        val localHours = cal.get(Calendar.HOUR_OF_DAY) +
            cal.get(Calendar.MINUTE) / 60.0 +
            cal.get(Calendar.SECOND) / 3600.0

        val sun = computeSunCoords(nowMs)
        val declRad = sun.subLatRad
        val declDeg = Math.toDegrees(declRad)
        val latRad = Math.toRadians(observerLatDeg.coerceIn(-62.0, 62.0))

        // Approximate solar noon in local clock hours from Equation of Time via subsolar lon vs TZ meridian
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        utcCal.timeInMillis = nowMs
        val utcH = utcCal.get(Calendar.HOUR_OF_DAY) +
            utcCal.get(Calendar.MINUTE) / 60.0 +
            utcCal.get(Calendar.SECOND) / 3600.0
        val eotHours = ((12.0 - utcH) * 15.0 - Math.toDegrees(sun.subLonRad)).let {
            var d = it % 360.0
            if (d > 180.0) d -= 360.0
            if (d < -180.0) d += 360.0
            d / 15.0
        }
        val solarNoonH = normHours(12.0 + eotHours)

        fun halfDayHours(altDeg: Double): Double {
            val altRad = Math.toRadians(altDeg)
            val cosH = (sin(altRad) - sin(latRad) * sin(declRad)) / (cos(latRad) * cos(declRad))
            return when {
                cosH <= -1.0 -> 12.0
                cosH >= 1.0 -> 0.0
                else -> Math.toDegrees(acos(cosH)) / 15.0
            }
        }

        val hBlue = halfDayHours(-6.0)
        val hRise = halfDayHours(-0.833)
        val hGold = halfDayHours(6.0)

        // Current solar elevation angle at local clock hour
        val hourAngleRad = Math.toRadians((localHours - solarNoonH) * 15.0)
        val sinAlt = sin(latRad) * sin(declRad) + cos(latRad) * cos(declRad) * cos(hourAngleRad)
        val curAltDeg = Math.toDegrees(asin(sinAlt.coerceIn(-1.0, 1.0)))

        return SolarDaySchedule(
            solarNoonHours = solarNoonH,
            blueDawnHours = normHours(solarNoonH - hBlue),
            sunriseHours = normHours(solarNoonH - hRise),
            goldenEndAmHours = normHours(solarNoonH - hGold),
            goldenStartPmHours = normHours(solarNoonH + hGold),
            sunsetHours = normHours(solarNoonH + hRise),
            blueDuskHours = normHours(solarNoonH + hBlue),
            currentLocalHours = localHours,
            currentSunAltDeg = curAltDeg,
            declinationDeg = declDeg,
            observerLatDeg = observerLatDeg
        )
    }
}
