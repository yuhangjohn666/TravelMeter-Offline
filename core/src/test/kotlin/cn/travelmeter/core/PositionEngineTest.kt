package cn.travelmeter.core

import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter

class PositionEngineTest {
    private fun fix(t: Long,origin: Origin = Origin.GNSS) = Fix(10000+t,t,Geo(31.221,121.455+t*2.1e-7),
        4.0,20.0,0.4,90.0,62.0,6.0,origin=origin)

    @Test fun speedAndPositionAreIndependentOfMapAndTransport() {
        for (mode in Mode.entries) {
            val engine = PositionEngine(mode)
            val j = Journey(mode,0)
            for (t in listOf(1000L,2000L,3000L)) {
                val f = fix(t)
                val r = engine.receive(f,t,true)!!
                assertEquals(f,engine.positions.best(t)?.fix)
                assertEquals(20.0,engine.positions.best(t)!!.measurement!!.display!!,0.001)
                val frame = j.record(r) { emptyList() }
                assertTrue(frame.nearby.isEmpty())
                assertNull(frame.sample.routeId)
            }
            assertEquals(40.0,j.stats.meters,0.001)
            assertEquals(0.0,engine.positions.best(3000)!!.measurement!!.acceleration!!,0.001)
        }
    }

    @Test fun noSpeedDoesNotRemoveACoordinate() {
        val e = PositionEngine(Mode.CAR)
        for (f in listOf(fix(1000).copy(speed=null),fix(2000).copy(speedAccuracy=12.0),
            fix(3000).copy(accuracy=105.0),fix(4000).copy(accuracy=null))) {
            val r=e.receive(f,f.mono,true)!!
            assertNull(r.display)
            assertEquals(f.pos,e.positions.best(f.mono)?.fix?.pos)
            if (!r.accepted) {
                assertNull(e.positions.best(f.mono)?.measurement)
                assertEquals(0.0,r.distance,0.0)
            }
        }
    }

    @Test fun networkCoarseAndCachedNeverSupplySpeed() {
        for ((origin,precise) in listOf(Origin.FUSED to false,Origin.NETWORK to true,Origin.GNSS to false)) {
            val e = PositionEngine(Mode.TRAIN)
            val f=fix(5000,origin)
            assertNull(e.receive(f,5000,precise))
            assertEquals(f,e.positions.best(5000)?.fix)
            assertNull(e.positions.best(5000)?.measurement)
            assertTrue(e.positions.best(35001)!!.cached)
            assertNull(e.positions.best(305001))
        }
        val e = PositionEngine(Mode.TRAIN)
        assertNull(e.receive(fix(5000),5001,true,cached=true))
        assertTrue(e.positions.best(5001)!!.cached)
        assertNull(e.positions.best(5001)!!.measurement)
        assertNull(e.receive(fix(20000),15000,true))
        assertNull(e.receive(fix(10000).copy(pos=Geo(99.0,0.0)),10000,true)?.display)
        assertEquals(5000L,e.positions.best(15000)?.fix?.mono)
    }

    @Test fun preferFreshGnssThenNetworkAndNeverDoubleCount() {
        val e=PositionEngine(Mode.TRAIN)
        e.receive(fix(1000),1000,true)
        assertNull(e.receive(fix(1000,Origin.FUSED),1250,true))
        assertNull(e.receive(fix(2000,Origin.NETWORK),2200,true))
        assertEquals(Origin.GNSS,e.positions.best(3000)?.fix?.origin)
        assertEquals(Origin.NETWORK,e.positions.best(6100)?.fix?.origin)
        assertNull(e.positions.best(6100)?.measurement)
        e.disable(Origin.NETWORK)
        assertTrue(e.positions.best(6100)!!.cached)
        e.disable(Origin.GNSS)
        assertNull(e.positions.best(6100))
    }

    @Test fun fusedFallbackIsLabelledAndCannotResumeManualOrJoinSegments() {
        val e=PositionEngine(Mode.TRAIN)
        val j=Journey(Mode.TRAIN,0)
        val manual=ManualSpeed(50.0,true,0)
        e.receive(fix(1000),1000,true)
        for (t in listOf(6500L,7500L,8500L)) {
            val r=e.receive(fix(t,Origin.FUSED),t,true)!!
            assertTrue(r.accepted)
            assertEquals(t==6500L,r.breakBefore)
            assertEquals(20.0,r.display!!,0.001)
            assertNull(r.height)
            assertNull(r.acceleration)
            assertEquals(manual,manual.after(r,t))
            val s=j.record(r) { emptyList() }.sample
            assertEquals(s,Codec.sample(Codec.encode(s)))
            assertTrue(StringWriter().apply { Export.csv(this,sequenceOf(s)) }.toString().contains("\"fused\""))
            assertTrue(StringWriter().apply { Export.gpx(this,"t",sequenceOf(s)) }.toString().contains("<tm:provider>fused</tm:provider>"))
        }
        val gps=e.receive(fix(9000),9000,true)!!
        assertTrue(gps.breakBefore)
        assertEquals(0.0,gps.distance,0.0)
        assertEquals(Origin.GNSS,e.positions.best(9000)!!.fix.origin)
    }

    @Test fun jumpDoesNotMoveTheMarkerAndStaleFixDoesNotRestartSpeed() {
        val e=PositionEngine(Mode.CAR)
        val f=fix(1000)
        e.receive(f,1000,true)
        val jump=e.receive(fix(2000).copy(pos=Geo(40.0,116.0)),2000,true)!!
        assertFalse(jump.accepted)
        assertEquals(f.pos,e.positions.best(2000)?.fix?.pos)
        assertFalse(e.receive(fix(2500),9000,true)!!.accepted)
        assertNull(e.positions.best(9000)?.measurement)
        assertTrue(e.positions.best(9000)!!.cached)
    }

    @Test fun weakPositionWithReliableGnssSpeedIsPreviewOnly() {
        val e=PositionEngine(Mode.TRAIN)
        val first=fix(1000).copy(accuracy=100.0)
        assertNull(e.receive(first,1000,true)!!.display)
        val f=fix(2000).copy(accuracy=105.0)
        val r=e.receive(f,2000,true)!!
        assertFalse(r.accepted)
        assertEquals(20.0,e.positions.best(2000)!!.display!!,0.001)
        assertEquals(f.pos,e.positions.best(2000)!!.fix.pos)
        assertNull(e.positions.best(2000)!!.measurement)
        assertNull(e.positions.best(7100)!!.display)
        val j=Journey(Mode.TRAIN,0)
        val sample=j.record(r) { fail("must not match a weak position"); emptyList() }.sample
        assertNull(j.stats.peak)
        assertEquals(0.0,j.stats.meters,0.0)
        assertNull(sample.reading.acceleration)
        assertEquals(sample,Codec.sample(Codec.encode(sample)))
        assertNull(e.receive(f.copy(mono=3000),3000,true)!!.display)
        assertNull(e.receive(fix(4000).copy(accuracy=99.0,speedAccuracy=6.0),4000,true)!!.display)
        assertNull(e.receive(fix(5000).copy(accuracy=99.0),5000,true)!!.display)
        assertNull(e.receive(fix(6000).copy(accuracy=99.0,speed=100.0),6000,true)!!.display)
    }

    @Test fun weakSatelliteSamplesDoNotEraseFusedMotionOrBridgeAProviderSwitch() {
        val e=PositionEngine(Mode.CAR)
        e.receive(fix(1000),1000,true)
        for (i in 2L..5L) {
            val t=i*1000
            e.receive(fix(t).copy(accuracy=180.0,speed=null),t,true)
            val fused=e.receive(fix(t,Origin.FUSED).copy(speed=null),t+300,true)!!
            assertTrue(fused.accepted)
            if(i<4) assertEquals(0.0,fused.distance,0.0)
            if(i>=4) assertEquals(20.0,e.positions.best(t+300)!!.display!!,0.1)
        }
        val j=PositionEngine(Mode.PLANE,initial=e.positions.coordinatesOnly())
        assertEquals(e.positions.best(5300)?.fix?.pos,j.positions.best(5300)?.fix?.pos)
        assertNull(j.positions.best(5300)?.display)
        val back=e.receive(fix(6000),6000,true)!!
        assertTrue(back.breakBefore)
        assertEquals(0.0,back.distance,0.0)
    }

    @Test fun preciseFusedDisplacementNeedsSustainedMotion() {
        val e=PositionEngine(Mode.CAR)
        val readings=(1L..3L).map {
            val f=fix(it*1000,Origin.FUSED).copy(speed=null)
            e.receive(f,f.mono,true)!!
        }
        assertNull(readings[0].display)
        assertNull(readings[1].display)
        assertEquals(20.0,readings[2].display!!,0.1)
        assertTrue("位移估速" in readings[2].flags)
    }
}
