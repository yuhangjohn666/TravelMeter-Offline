package cn.travelmeter.core

import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter

class ModeDetectorTest {
    private fun fix(t:Int, kmh:Double=200.0) = Fix(100000L+t*1000,1000L*t,
        Geo(0.0,t*kmh/3.6/111195.08),4.0,kmh/3.6,.45)
    private fun PositionEngine.put(f:Fix,auto:Boolean=true) = receive(f,f.mono,true,automatic=auto)

    @Test fun thresholdIsStrictForTrainAndInclusiveForPlane() {
        for ((speed,target) in listOf(150.0 to Mode.CAR,150.1 to Mode.TRAIN,499.9 to Mode.TRAIN,
            500.0 to Mode.PLANE,870.0 to Mode.PLANE)) {
            val e=PositionEngine(Mode.CAR)
            repeat(10) { e.put(fix(it,speed)); assertEquals(Mode.CAR,e.mode) }
            val r=e.put(fix(10,speed))!!
            assertEquals(target,e.mode)
            assertTrue(r.accepted)
            assertEquals(speed,r.speed!!*3.6,.001)
            assertEquals(r.raw.pos,e.positions.best(10000)!!.fix.pos)
        }
    }

    @Test fun lowQualityOrManualOrRepeatedPositionsNeverTrigger() {
        for (case in 0..9) {
            val e=PositionEngine(Mode.CAR)
            repeat(30) { t ->
                val f=fix(t)
                when(case) {
                    0 -> e.put(f.copy(accuracy=38.0))
                    1 -> e.put(f.copy(speedAccuracy=5.0))
                    2 -> e.put(f.copy(speed=null))
                    3 -> e.put(f.copy(origin=Origin.NETWORK))
                    4 -> e.put(f.copy(pos=Geo(0.0,0.0)))
                    5 -> e.put(f,false)
                    6 -> e.receive(f,f.mono,true,cached=true)
                    7 -> e.receive(f,f.mono,false)
                    8 -> e.receive(f,f.mono+4500,true)
                    9 -> e.put(f.copy(speed=225.0))
                }
            }
            assertEquals(Mode.CAR,e.mode)
        }
    }
    @Test fun gapsDropsAndSourceChangesRestartTimer() {
        for (case in 0..3) {
            val e=PositionEngine(Mode.CAR)
            repeat(8) { e.put(fix(it)) }
            when(case) {
                0 -> e.put(fix(8).copy(speed=41.5))
                1 -> e.put(fix(8).copy(speedAccuracy=12.0))
                2 -> e.disable(Origin.GNSS)
                3 -> e.put(fix(8).copy(origin=Origin.FUSED))
            }
            val start=if (case==3) 13 else 9
            for (t in start until start+10) { e.put(fix(t)); assertEquals(Mode.CAR,e.mode) }
            e.put(fix(start+10))
            assertEquals(Mode.TRAIN,e.mode)
        }
    }
    @Test fun trainCanBecomePlaneAndDoesNotDowngradeOnLanding() {
        val e=PositionEngine(Mode.TRAIN)
        for (t in 0..12) e.put(fix(t,920.0))
        assertEquals(Mode.PLANE,e.mode)
        for (t in 30..50) e.put(fix(t,18.0))
        assertEquals(Mode.PLANE,e.mode)
        e.select(Mode.CAR)
        assertEquals(Mode.CAR,e.mode)
        assertEquals(fix(50,18.0).pos,e.positions.best(50000)!!.fix.pos)
    }
    @Test fun timingJitterIsToleratedButSystematicErrorAndOscillationAreNot() {
        // Displacement ratios observed during a constant-speed emulated journey.
        val ratios=listOf(.88,.97,1.25,.73,1.29,1.01,.98,1.01,.97,1.04)
        for (case in 0..2) {
            val engine=PositionEngine(Mode.CAR)
            var meters=0.0
            for(t in 0..10) {
                if (t>0) meters+=60.0*when (case) {
                    0 -> ratios[t-1]
                    1 -> .69
                    else -> if(t%2==0) 1.0 else -1.0
                }
                engine.put(fix(t,216.0).copy(pos=Geo(0.0,meters/111195.08)))
            }
            assertEquals(if(case==0) Mode.TRAIN else Mode.CAR,engine.mode)
        }
    }
    @Test fun modeSwitchPreservesTrackStatisticsAndTimeline() {
        val e=PositionEngine(Mode.CAR)
        val j=Journey(Mode.CAR,0)
        val rows=(0..15).map { t ->
            val r=e.put(fix(t))!!
            if (j.mode != e.mode) j.select(e.mode)
            j.record(r) { emptyList() }.sample
        }
        assertEquals(16,j.stats.valid)
        assertEquals(15*200.0/3.6,j.stats.meters,.01)
        assertEquals(1,rows.count { it.reading.breakBefore })
        val csv=StringWriter()
        Export.csv(csv,rows.asSequence(),listOf(SpeedNote(101000,1000,22.0,"手动参考")),
            listOf(ModeChange(110000,10000,Mode.CAR,Mode.TRAIN,true)))
        val lines=csv.toString().lines()
        assertTrue(lines[2].contains("manual"))
        assertTrue(lines[12].contains("汽车 → 火车"))
        assertTrue(lines[12].contains("\"mode\""))
    }
}
