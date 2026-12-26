package com.nullxoid.android.edge.vault

import java.time.*
import java.time.temporal.ChronoUnit
import kotlin.math.*

internal enum class SunEvent(val label: String) {
    DAWN("Dawn"), RISE("Sunrise"), SET("Sunset"), DUSK("Dusk")
}

internal data class SolarPlace(val lat: Double, val lon: Double, val zone: String, val twilight: Int=6) {
    init {
        require(lat in -90.0..90.0 && lon in -180.0..180.0 && zone in ZoneId.getAvailableZoneIds())
        require(twilight in setOf(6,12,18))
    }
    override fun toString() = "SolarPlace(private)"
}

internal data class SunRule(val event: SunEvent, val minutes: Int) {
    init { require(minutes in -720..720) }
    val label get() = event.label + if(minutes==0) "" else " "+(if(minutes>0)"+" else "")+minutes+" min"
    fun resolve(day: LocalDate, place: SolarPlace?): ZonedDateTime? =
        place?.let { Solar.times(day,it)[event]?.plusMinutes(minutes.toLong()) }
}

/** NOAA solar equations, geometric centre altitude. No horizon or elevation data.
 * Walk real instants between successive local midnights, including 23/25 hour days.
 * Return absent events as null. No invented midnight in a polar day or night.
 */
internal object Solar {
    private fun altitude(epoch: Long, place: SolarPlace): Double {
        val t=(epoch/86400.0-10957.5)/36525.0
        fun rad(deg: Double)=Math.toRadians(deg)
        val mean=rad((280.46646+t*(36000.76983+0.0003032*t))%360)
        val anomaly=rad(357.52911+t*(35999.05029-0.0001537*t))
        val e=0.016708634-t*(0.000042037+0.0000001267*t)
        val centre=sin(anomaly)*(1.914602-t*(0.004817+0.000014*t))+
            sin(2*anomaly)*(0.019993-0.000101*t)+sin(3*anomaly)*0.000289
        val omega=rad(125.04-1934.136*t)
        val lambda=mean+rad(centre-0.00569-0.00478*sin(omega))
        val ob=rad(23+(26+(21.448-t*(46.815+t*(0.00059-t*0.001813)))/60)/60+0.00256*cos(omega))
        val dec=asin(sin(ob)*sin(lambda))
        val y=tan(ob/2).let { it*it }
        val eq=4*Math.toDegrees(y*sin(2*mean)-2*e*sin(anomaly)+4*e*y*sin(anomaly)*cos(2*mean)
            -0.5*y*y*sin(4*mean)-1.25*e*e*sin(2*anomaly))
        val hour=rad(Math.floorMod(epoch,86400L)/240.0+place.lon+eq/4-180)
        val lat=rad(place.lat)
        return Math.toDegrees(asin((sin(lat)*sin(dec)+cos(lat)*cos(dec)*cos(hour)).coerceIn(-1.0,1.0)))
    }

    fun times(day: LocalDate, place: SolarPlace): Map<SunEvent,ZonedDateTime> {
        val zone=ZoneId.of(place.zone)
        val start=day.atStartOfDay(zone).toEpochSecond()
        val finish=day.plusDays(1).atStartOfDay(zone).toEpochSecond()
        val found=mutableMapOf<SunEvent,ZonedDateTime>()
        var lo=start-1
        var a=altitude(lo,place)
        val thresholds=doubleArrayOf(-place.twilight.toDouble(),-0.833)
        while(lo<finish-1) {
            val hi=minOf(finish-1,lo+180)
            val b=altitude(hi,place)
            for(limit in thresholds) {
                if((a>=limit)==(b>=limit)) continue
                val rising=a<b
                val event=if(limit == -0.833) {
                    if(rising) SunEvent.RISE else SunEvent.SET
                } else if(rising) SunEvent.DAWN else SunEvent.DUSK
                var left=lo
                var right=hi
                while(right-left>1) {
                    val mid=left+(right-left)/2
                    if((altitude(mid,place)>=limit)==rising) right=mid else left=mid
                }
                val instant=Instant.ofEpochSecond(right).atZone(zone)
                val rounded=instant.plusSeconds(30).truncatedTo(ChronoUnit.MINUTES)
                found.putIfAbsent(event,if(rounded.toLocalDate()==day) rounded else instant.truncatedTo(ChronoUnit.MINUTES))
            }
            lo=hi
            a=b
        }
        return found
    }
}
