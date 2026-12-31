package cn.travelmeter

import org.junit.Assert.*
import org.junit.Test

class LiveLayoutTest {
    @Test fun liveControlsRemainOnScreen() {
        for (width in listOf(280f,320f,376f,425f,520f,676f,724f,860f)) {
            for (height in listOf(268f,296f,352f,480f,650f,800f)) {
                val l=LiveLayout(width,height)
                assertTrue(l.dockInset >= 8f)
                assertTrue(l.dockInset + l.dockWidth <= width)
                assertTrue(l.infoRoom >= 138f)
                assertTrue(l.fadeEnd <= height - 46f)
                assertTrue(l.readout < l.fadeEnd)
                assertTrue(l.dockTop > l.readout)
                assertTrue(l.pinY-24f >= l.readout)
                if (width <= 735f) assertTrue(l.pinY+24f <= l.dockTop)
            }
        }
    }

    @Test fun portraitCentersBottomActions() {
        val l=LiveLayout(376f,700f)
        assertEquals((l.width-l.dockWidth)/2,l.dockInset,.001f)
        assertFalse(l.sideInfo)
        assertTrue(l.readout < l.height * .34f)
        assertTrue(l.pinY > l.fadeEnd)
    }

    @Test fun landscapeMovesActionsToRightAndReservesRoomForTrip() {
        for ((w,h) in listOf(520f to 296f,724f to 352f,800f to 332f)) {
            val l=LiveLayout(w,h)
            assertTrue(l.compact && l.sideInfo)
            assertEquals(12f,l.dockInset,0f)
            assertTrue(l.infoRoom+24 < w-l.dockWidth-l.dockInset)
            assertTrue(l.dockBottom>=38f)
        }
    }
}
