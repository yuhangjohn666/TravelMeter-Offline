package cn.travelmeter

import org.junit.Assert.*
import org.junit.Test

class RailLayoutTest {
    @Test fun closeAndRegionalScalesOmitMinorStops() {
        assertFalse(StationPolicy.showMinor(4.35))
        assertFalse(StationPolicy.showMinor(24.99))
        assertTrue(StationPolicy.showMinor(40.0))
        assertFalse(StationPolicy.showMinor(150.0))
        assertTrue(StationPolicy.important("石家庄站"))
        assertTrue(StationPolicy.important("沙城"))
        assertFalse(StationPolicy.important("沙城东"))
        assertFalse(StationPolicy.important("北京路"))
    }

    @Test fun branchedAndUnorderedStopListsDoNotDependOnArrayEnds() {
        for(name in listOf("南口","延庆","沙城")) assertTrue(StationPolicy.terminal("S2线",name,5))
        assertFalse(StationPolicy.terminal("S2线","康庄",5))
        assertTrue(StationPolicy.terminal("京沪铁路","上海",157))
        assertFalse(StationPolicy.terminal("京沪铁路","北园",157))
        assertFalse(StationPolicy.terminal("京广铁路","房山东",209))
    }

    @Test fun parallelTracksAndStationNamesShareCollisionChecks() {
        val field=LabelField(370f,640f,1f)
        val a=RailSpan(field)
        val b=RailSpan(field)
        a.segment(178f,-150f,178f,1000f)
        b.segment(181f,-600f,181f,1200f)
        val left=a.place(73f)!!
        val right=b.place(81f)!!
        assertFalse(left.pad(6f).overlaps(right))
        val station=field.pointLabel(178f,left.y,30f)
        if (station!=null) assertFalse(station.overlaps(left) || station.overlaps(right))
        assertTrue(left.x==178f && right.x==181f)
    }

    @Test fun panAndZoomPickNewGeographicAnchorsEvenWithBothEndsOffscreen() {
        fun anchor(shift:Float,scale:Float):Float {
            val field=LabelField(370f,600f,1f)
            field.exclude(LabelBox(0f,0f,240f,600f))
            val line=RailSpan(field)
            line.segment(-1000*scale+shift,300f,1000*scale+shift,300f)
            val box=line.place(72f)!!
            assertTrue(box.left>=240 && box.right<=370)
            return (box.x-shift)/scale
        }
        val initial=anchor(0f,1f)
        assertTrue(anchor(170f,1f)<initial-150f)
        assertEquals(initial/2,anchor(0f,2f),.01f)
        assertEquals(initial,anchor(0f,1f),.01f)
    }

    @Test fun noAnchorAcrossDisconnectedSegmentsOrTinyVisibleEnds() {
        val field=LabelField(400f,600f,1f)
        val span=RailSpan(field)
        span.segment(-20f,-20f,100f,-5f)
        span.segment(410f,350f,450f,350f)
        span.segment(-2500f,250f,15f,250f)
        assertNull(span.place(50f))
        assertEquals(15f,span.length,.01f)
    }

    @Test fun clearStretchIsPreferredToACrossing() {
        val field=LabelField(380f,540f,1f)
        val horizontal=RailSpan(field)
        horizontal.segment(0f,270f,380f,270f)
        RailSpan(field).segment(180f,0f,180f,540f)
        val box=horizontal.place(66f)!!
        assertFalse(180f in box.left..box.right)
        assertEquals(270f,box.y,.01f)
    }

    @Test fun labelsAreDroppedWhereNoRoomRemains() {
        val field=LabelField(360f,640f,1f)
        field.exclude(LabelBox(0f,0f,360f,640f))
        val span=RailSpan(field)
        span.segment(10f,15f,345f,640f)
        assertNull(span.place(80f))
        assertNull(field.pointLabel(80f,80f,30f))
    }
}
