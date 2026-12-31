package cn.travelmeter.core

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs

class EngineTest {
    private fun point(x: Int, y: Int = 0) = Geo(y / 111195.08,x / 111195.08)
    private fun fix(t: Int, x: Int = t * 20) = Fix(100000L+t*1000, t*1000L, point(x), 4.0,
        20.0,0.3,90.0,100.0,4.0)
    private val rail = Way("rail",listOf(point(-90),point(130)),Mode.TRAIN,"铁路","测试线")
    private val bridge = rail.copy(id = "bridge",points = listOf(point(130),point(200)),structure = Structure.BRIDGE,
        kind = "铁路桥梁")
    private val end = rail.copy(id = "end",points = listOf(point(200),point(460)))
    @Test fun nativeSpeedAndDistance() {
        val j = Journey(Mode.TRAIN,0)
        repeat(11) { j.record(fix(it)) { emptyList() } }
        assertEquals(200.0,j.stats.meters,0.01)
        assertEquals(72.0,j.stats.peak!! * 3.6,0.01)
        assertEquals(20.0,j.stats.peak!!,0.01)
    }
    @Test fun noMapsOrReliableNativeSpeedStillAllowsDisplacement() {
        for (v in listOf(0.0,null,20.0)) {
            val j=Journey(Mode.TRAIN,0)
            var manual=ManualSpeed(95.0,true,-1)
            repeat(6) { i ->
                val r=j.record(fix(i).copy(speed=v,speedAccuracy=if(v==20.0) 9.0 else .5)) { emptyList() }.sample.reading
                if (i>=2) {
                    assertEquals(20.0,r.speed!!,.01)
                    assertTrue("位移估速" in r.flags)
                    assertNull(r.acceleration)
                    assertEquals(v,r.raw.speed)
                }
                manual=manual.after(r,r.raw.mono)!!
            }
            assertEquals(0,manual.streak)
        }
    }
    @Test fun resetDisplacementAfterSignalLoss() {
        val t=Telemetry(Mode.CAR,0)
        repeat(6) { t.process(fix(it).copy(speed=0.0)) }
        t.interrupt()
        assertEquals(0.0,t.process(fix(6).copy(speed=0.0)).display!!,0.0)
        assertEquals(0.0,t.process(fix(7).copy(speed=0.0)).display!!,0.0)
    }
    @Test fun explicitRestartAcceptsNewAreaWithoutBridgingDistance() {
        val j=Journey(Mode.TRAIN,0)
        j.record(fix(0)) { emptyList() }
        j.interrupt()
        val r=j.record(fix(1).copy(pos=Geo(30.6,114.4),speed=80.0)) { emptyList() }.sample.reading
        assertTrue(r.accepted && r.breakBefore)
        assertEquals(80.0,r.display!!,0.0)
        assertEquals(0.0,r.distance,0.0)
        assertNull(r.acceleration)
    }
    @Test fun zeroMotionAndRawPreservation() {
        val j = Journey(Mode.TRAIN,0)
        repeat(50) { t ->
            val r = j.record(fix(t,t%3).copy(speed=0.34)) { emptyList() }.sample.reading
            assertEquals(0.34,r.raw.speed!!,0.0)
            assertEquals(0.0,r.display!!,0.0)
        }
        assertEquals(0.0,j.stats.meters,0.0)
    }
    @Test fun rejectsBadValuesAndSplitsTrack() {
        val t = Telemetry(Mode.TRAIN,0)
        t.process(fix(0))
        assertFalse(t.process(fix(0)).accepted)
        assertFalse(t.process(fix(1,900)).accepted)
        val r = t.process(fix(2).copy(speed=105.0,altitude=1200.0))
        assertNull(r.height)
        assertNull(r.speed)
        assertEquals(0.0,r.distance,0.0)
        assertTrue(t.process(fix(3)).accepted)
        val gap = t.process(fix(60))
        assertTrue(gap.breakBefore)
        assertEquals(0.0,gap.distance,0.0)
        assertNull(t.process(fix(61).copy(speedAccuracy = 12.0)).speed)
        assertNull(t.process(fix(62).copy(speed = Double.NaN)).speed)
    }
    @Test fun parallelWaysAreAmbiguous() {
        val j = Journey(Mode.TRAIN,0)
        repeat(5) {
            val s = j.record(fix(it)) { listOf(
                rail.copy(points=listOf(point(-90,4),point(130,4))),
                rail.copy(id="second",name="另一路",points=listOf(point(-90,-4),point(130,-4)))) }
            assertNull(s.sample.routeId)
        }
    }
    @Test fun sharedServicesAreNotASecondTrack() {
        val w=GeoJson.parse(JSONObject("""{"type":"Feature","id":"way/31",
            "properties":{"railway":"rail","name":"京包线","tm:nodes":"10|20",
            "tm:lines":"京包铁路|S2线","tm:services":"S2线"},
            "geometry":{"type":"LineString","coordinates":[[-0.002,0],[0.004,0]]}}"""),"","test")!!
        assertEquals(10L to 20L,w.endpoints)
        assertEquals(setOf("京包铁路","S2线"),w.lines)
        val j=Journey(Mode.TRAIN,0)
        val sample=(0..4).map { j.record(fix(it)) { listOf(w) }.sample }.last()
        assertEquals("way/31",sample.routeId)
        assertEquals("京包线 · 可经由 S2线",sample.route)
        assertEquals(sample,Codec.sample(Codec.encode(sample)))
    }
    @Test fun parallelTracksRemainDistinctDespiteSharedServiceAndRepeatedBias() {
        val a=rail.copy(points=listOf(point(-50),point(700)),services=setOf("市郊"),endpoints=1L to 2L)
        val b=a.copy(id="b",name="另一条线",points=listOf(point(-50,8),point(700,8)),endpoints=3L to 4L)
        val j=Journey(Mode.TRAIN,0)
        repeat(20) { t ->
            assertNull(j.record(fix(t).copy(pos=point(t*20,2),accuracy=8.0)) { listOf(a,b) }.sample.route)
        }
        repeat(6) { t ->
            val result=j.record(fix(t+20)) { listOf(a,b) }
            if(t==5) assertEquals(a.id,result.sample.routeId)
        }
    }
    @Test fun inactiveRailTagsAreNotCandidates() {
        for(flag in listOf("disused","razed","abandoned","removed","construction","demolished")) {
            val json=JSONObject("""{"type":"Feature","properties":{"railway":"rail","$flag":"yes"},
                "geometry":{"type":"LineString","coordinates":[[116,40],[116.001,40]]}}""")
            assertNull(GeoJson.parse(json,"","test"))
        }
    }
    @Test fun repeatDoesNotInflateDistanceAndTrackChecksHeading() {
        val j=Journey(Mode.TRAIN,0)
        repeat(5) { t ->
            val r=j.record(fix(t).copy(bearing=0.0)) { listOf(rail) }.sample.reading
            if (t>0) {
                assertEquals(90.0,r.heading!!,.01)
                assertEquals(0.0,r.raw.bearing!!,.01)
            }
        }
        repeat(20) { i ->
            val r=j.record(fix(i+5,80)) { listOf(rail) }.sample.reading
            assertNull(r.speed)
            assertEquals(20.0,r.raw.speed!!,.01)
            assertEquals(0.0,r.distance,0.0)
        }
        assertEquals(80.0,j.stats.meters,.01)
    }
    @Test fun headingAndModeBeatNearest() {
        val j = Journey(Mode.TRAIN,0)
        repeat(4) { t ->
            val s = j.record(fix(t)) { listOf(
                rail.copy(id="car",mode=Mode.CAR),
                rail.copy(id="cross",name="垂直线",points=listOf(point(40,-99),point(40,99))),
                rail.copy(points=listOf(point(-90,5),point(130,5)))) }
            if (t==2) assertEquals("rail",s.sample.routeId)
        }
    }
    @Test fun anticipatesAndClosesPassage() {
        val j = Journey(Mode.TRAIN,0)
        val frames = (0..14).map { j.record(fix(it)) { listOf(rail,bridge,end) } }
        assertEquals("即将经过",frames[5].sample.status)
        assertEquals("正在经过",frames[8].sample.status)
        assertEquals("已经通过",frames.last().sample.status)
        val changes = frames.flatMap { it.encounter.changed }
        assertEquals(2,changes.size)
        assertEquals(107000L,changes.first().enter)
        assertNotNull(changes.last().leave)
        assertNull(changes.first().name)
        assertNull(changes.first().length)
        assertEquals(changes.last(),Codec.passage(Codec.encode(changes.last())))
    }
    @Test fun noRoadMatchForPlane() {
        val j = Journey(Mode.PLANE,0)
        repeat(4) { assertNull(j.record(fix(it)) { listOf(rail) }.sample.routeId) }
    }
    @Test fun missingSpeedAndSpeedSpikeDoNotAlterRawFix() {
        val t=Telemetry(Mode.CAR,0)
        t.process(fix(0))
        val fromMove=t.process(fix(1).copy(speed=null))
        assertNull(fromMove.raw.speed)
        assertEquals(20.0,fromMove.speed!!,.02)
        assertTrue("位移估速" in fromMove.flags)
        val bad=Sample(t.process(fix(2).copy(speed=100.0,altitude=Double.NaN)))
        val copy=Codec.sample(Codec.encode(bad))
        assertNull(copy.reading.speed)
        assertEquals(100.0,copy.reading.raw.speed!!,0.0)
        assertTrue(copy.reading.raw.altitude!!.isNaN())
        assertNull(copy.reading.height)
    }
    @Test fun tunnelLossNeverCreatesAConfirmedExit() {
        val tunnel=bridge.copy(kind="铁路隧道",structure=Structure.TUNNEL)
        val j=Journey(Mode.TRAIN,0)
        val events=(0..8).flatMap {
            j.record(fix(it)) { listOf(rail,tunnel,end) }.encounter.changed
        }
        assertTrue(events.single().tunnel)
        assertNull(events.single().leave)
        val noSignal=j.record(fix(10).copy(accuracy=200.0)) { listOf(rail,tunnel,end) }
        assertNull(noSignal.encounter.current)
        assertTrue(noSignal.encounter.changed.isEmpty())
        val after=j.record(fix(50,300)) { listOf(end) }
        assertTrue(after.sample.reading.breakBefore)
        assertTrue(after.encounter.changed.isEmpty())
    }
    @Test fun highwayTagAndVehicleModeMatter() {
        val raw=JSONObject("""{"type":"Feature","id":"test","properties":{"highway":"primary","ref":"G107","tunnel":"yes","tunnel:name":"测试隧道","length":"~50"},
            "geometry":{"type":"LineString","coordinates":[[-0.001,0],[0.002,0]]}}""")
        val road=GeoJson.parse(raw,"1","测试")!!
        assertEquals("国道",road.category)
        assertEquals("测试隧道",road.structureName)
        assertNull(road.lengthM)
        val car=Journey(Mode.CAR,0)
        repeat(4) { i ->
            val s=car.record(fix(i)) { listOf(rail,road) }.sample
            if (i>0) assertEquals("test",s.routeId)
        }
    }
    @Test fun replayOverRealOsmBridge() {
        val ways=File("../app/src/main/assets/beijing.geojsonl").useLines { lines ->
            lines.mapIndexedNotNull { i,s -> GeoJson.parse(JSONObject(s),i.toString(),"© OpenStreetMap contributors") }.toList()
        }
        val j=Journey(Mode.TRAIN,0)
        val rows=(0..20).map { i ->
            val loc=Geo(39.90064-i*.000018,116.42860+i*.00020)
            j.record(fix(i).copy(pos=loc,speed=16.0,bearing=0.0)) { ways }
        }
        val passage=rows.flatMap { it.encounter.changed }.first { it.wayId=="way/24851370" && it.leave!=null }
        assertEquals("京沪线",passage.route)
        assertNull(passage.name)
        assertNull(passage.length)
        assertTrue(passage.enter!! < passage.leave!!)
        val csv=StringWriter()
        Export.csv(csv,rows.map { it.sample }.asSequence())
        assertTrue(csv.toString().contains("https://www.openstreetmap.org/copyright"))
        assertTrue(j.stats.meters > 0.0)
    }
    @Test fun geoJsonAvoidsGuessing() {
        val json = JSONObject("""{"type":"Feature","properties":{"railway":"rail","bridge":"yes","name":"干线"},
            "geometry":{"type":"LineString","coordinates":[[116.4,39.9],[116.5,39.9]]}}""")
        val w = GeoJson.parse(json,"a","测试")!!
        assertNull(w.lengthM)
        assertNull(w.structureName)
        assertEquals(39.9,w.points.first().lat,0.0)
        assertTrue(Grid.index(w).intersect(Grid.around(Geo(39.9,116.45),100.0).toSet()).isNotEmpty())
        json.getJSONObject("properties").put("bridge:name","桥一").put("bridge:length","1.25 km")
        assertEquals(1250.0,GeoJson.parse(json,"a","测试")!!.lengthM!!,0.0)
    }
    @Test fun roundTripAndExport() {
        val t = Telemetry(Mode.TRAIN,0)
        val rows = listOf(fix(0),fix(1,700),fix(2),fix(30)).map {
            Sample(t.process(it),route="=SUM(8),\"x\"")
        }
        assertEquals(rows,rows.map { Codec.sample(Codec.encode(it)) })
        val out = StringWriter()
        Export.gpx(out,"A & B < > ",rows.asSequence())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(out.toString().byteInputStream())
        assertEquals(3,doc.getElementsByTagName("trkseg").length)
        assertEquals(3,doc.getElementsByTagName("trkpt").length)
        val csv = StringWriter()
        Export.csv(csv,rows.asSequence())
        assertTrue(csv.toString().contains("'=SUM"))
        assertTrue(csv.toString().contains("位置跳变"))
    }
    @Test fun packagedDataParsesAndIndexes() {
        val ways = File("../app/src/main/assets/beijing.geojsonl").useLines { lines ->
            lines.mapIndexedNotNull { i,s -> GeoJson.parse(JSONObject(s),i.toString(),"OSM") }.toList()
        }
        assertTrue(ways.size>1500)
        assertTrue(ways.all { Grid.index(it).isNotEmpty() })
        assertTrue(ways.any { it.name=="京沪线" && it.structure==Structure.TUNNEL })
        assertTrue(ways.any { it.category=="铁路车站" && abs(it.anchor.lat - 39.90)<0.01 })
    }
}
