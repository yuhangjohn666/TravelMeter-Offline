package cn.travelmeter.core

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter

class SpeedTrendTest {
    private fun fix(ms: Long, speed: Double?=15.0) = Fix(100000L+ms,ms,
        Geo(30.0,116+ms*0.00000017),5.0,speed,0.25,90.0)
    @Test fun needsThreeSamplesAndComputesSignedSiSlope() {
        for (slope in listOf(1.2,-2.0,0.0)) {
            val t=Telemetry(Mode.TRAIN,0)
            val readings=listOf(0L,900L,2100L,3250L,4600L).map { t.process(fix(it,20+slope*it/1000.0)) }
            assertNull(readings[0].acceleration)
            assertNull(readings[1].acceleration)
            for (r in readings.drop(2)) assertEquals(slope,r.acceleration!!,1e-8)
        }
    }
    @Test fun poorFixGapAndFallbackRestartTrend() {
        for (invalid in listOf(fix(3000,null),fix(3000,130.0),fix(3000).copy(speedAccuracy=2.0),
            fix(3000).copy(accuracy=84.0),fix(1800),fix(2001))) {
            val t=Telemetry(Mode.TRAIN,0)
            repeat(3) { t.process(fix(it*1000L)) }
            assertNull(t.process(invalid).acceleration)
            assertNull(t.process(fix(4000)).acceleration)
            assertNull(t.process(fix(9000)).acceleration)
            assertNull(t.process(fix(10000)).acceleration)
            assertEquals(0.0,t.process(fix(11000)).acceleration!!,0.0)
            t.interrupt()
            assertNull(t.process(fix(12000)).acceleration)
        }
    }
    @Test fun inputRangeAndDecimalSeparator() {
        assertEquals(301.5,ManualSpeed.parse("301,5",Mode.TRAIN)!!,0.0)
        assertEquals(0.0,ManualSpeed.parse("0",Mode.CAR)!!,0.0)
        for (x in listOf("-5","NaN","0.00","1e3","","325","99..3","3000"))
            assertNull(ManualSpeed.parse(x,Mode.CAR))
    }
    @Test fun handoffRequiresThreeNewReliableSamples() {
        val t=Telemetry(Mode.TRAIN,0)
        var m=ManualSpeed(274.0,true,1000)
        fun read(ms: Long)=t.process(fix(ms))
        m=m.after(read(1000),1000)!!
        assertEquals(0,m.streak)
        m=m.after(read(2000),2000)!!
        assertEquals(1,m.streak)
        m=m.after(t.process(fix(3000,null)),3000)!!
        assertEquals(0,m.streak)
        m=m.after(read(4000),4000)!!
        m=m.after(read(8500),8500)!!
        assertEquals(1,m.streak)
        m=m.after(read(9500),9500)!!
        assertNull(m.after(read(10500),10500))
        val pinned=ManualSpeed(55.0,false,10500)
        repeat(5) { assertEquals(pinned,pinned.after(read(11500+it*1000L),11500+it*1000L)) }
    }
    @Test fun legacyRowsAndNewAccelerationSurviveStorage() {
        val t=Telemetry(Mode.CAR,0)
        val row=List(3) { Sample(t.process(fix(it*1000L,12.0+it))) }.last()
        val modern=Codec.encode(row)
        assertEquals(row,Codec.sample(modern))
        val legacy=JSONArray(modern).apply { remove(31); remove(30) }
        assertNull(Codec.sample(legacy.toString()).reading.acceleration)
        assertEquals(row.reading.raw,Codec.sample(legacy.toString()).reading.raw)
    }
    @Test fun noSyntheticPointsOrMileageFromManualNotes() {
        val j=Journey(Mode.TRAIN,0)
        val rows=listOf(0L,1000L,22000L).map { j.record(fix(it)) { emptyList() }.sample }
        val notes=listOf(SpeedNote(102000,2000,280.5,"手动参考"),SpeedNote(120000,20000,null,"恢复"))
        val csv=StringWriter()
        Export.csv(csv,rows.asSequence(),notes)
        val lines=csv.toString().lines().filter { it.isNotBlank() }.map { it.split(",") }
        assertTrue(lines.all { it.size==33 })
        assertEquals(listOf("gnss","manual","resume","gnss"),lines.drop(2).map { it[31].trim('"') })
        assertTrue(lines[3].subList(2,18).all { it.isEmpty() })
        assertEquals("280.5",lines[3][32])
        assertEquals(15.0,j.stats.meters,0.001)
        assertEquals(15.0,j.stats.peak!!,0.001)
        val gpx=StringWriter()
        Export.gpx(gpx,"test",rows.asSequence())
        assertFalse(gpx.toString().contains("280.5"))
    }
}
