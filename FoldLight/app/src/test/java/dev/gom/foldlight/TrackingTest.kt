package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class TrackingTest {
    @Test fun lateFirstTextureRetargetsWithoutSkippingStart() {
        val g=ScreenMotion()
        g.sample(180f,0,true)
        for ((i,deg) in listOf(164f,152f,141f,131f,130f,120f,118f,110f,107f).withIndex())
            assertTrue(g.sample(deg,10L+i*35))
        assertEquals(180f,g.motion.value,0f)
        assertEquals(107f,g.motion.target,0f)
        repeat(4) {
            val old=g.motion.value
            assertTrue(g.motion.step(.016f))
            assertTrue(g.motion.value<old && g.motion.value>107f)
        }
        repeat(40) {g.motion.step(.016f)}
        assertEquals(107f,g.motion.value,0f)
        assertTrue(g.wantsFrame(3600000))
    }
    @Test fun coarseFirstMeasurementDoesNotBecomeTheFirstRenderedPose() {
        val g=ScreenMotion()
        for (end in listOf(0f,180f)) {
            g.sample(end,1)
            g.sample(90f,300000)
            assertEquals(end,g.motion.value,0f)
            g.motion.step(.008f)
            assertTrue(g.motion.value>minOf(end,90f) && g.motion.value<maxOf(end,90f))
            repeat(80){g.motion.step(.008f)}
            assertEquals(90f,g.motion.value,0f)
        }
    }
    @Test fun oppositeDirectionDuringFirstUploadHasNoQueuedReplay() {
        val g=ScreenMotion()
        g.sample(180f,0)
        g.sample(112f,100)
        g.sample(154f,120)
        repeat(50) {
            g.motion.step(.016f)
            assertTrue(g.motion.value>=154f)
        }
        assertEquals(154f,g.motion.value,0f)
        g.sample(172f,1600)
        assertFalse(g.wantsFrame(1600))
        assertEquals(180f,g.motion.value,0f)
    }
    @Test fun thousandGesturesWithSleepAndEndpointNoise() {
        val g=ScreenMotion()
        val latch=OpenLatch()
        var time=0L
        repeat(1000) {
            for (a in listOf(172,166,164,134,118,97,114,155,172)) {
                val input=latch.resolve(a.toFloat())
                g.sample(input,time)
                repeat(6) {g.motion.step(.008f)}
                if (a==97) {
                    repeat(80) {g.motion.step(.008f)}
                    time+=10000
                    assertTrue(g.wantsFrame(time))
                    assertEquals(97f,g.motion.value,0f)
                }
                assertEquals(a<165,g.wantsFrame(time))
                if(a>=165) assertEquals(180f,g.motion.value,0f)
                time+=48
            }
        }
    }
}
