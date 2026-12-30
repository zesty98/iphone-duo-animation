package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class Fold7RegressionTest {
    private val trace=listOf(81,93,103,109,113,125,139,149,153,161,172)
    @Test fun reported172EndsCaptureWithoutAnotherSample() {
        val stop=OpenLatch()
        val gate=ScreenMotion()
        for ((i,value) in trace.withIndex()) {
            val current=stop.resolve(value.toFloat())
            val stamp=i*100L
            assertTrue(gate.sample(current,stamp))
            assertEquals(value<170,gate.wantsFrame(stamp))
            if (value==172) assertEquals(180f,renderAngle(current),0f)
        }
        assertTrue(stop.open)
        assertNull(gate.heldAngle(1000))
        assertFalse(gate.wantsFrame(100000))
    }
    @Test fun repeatedCyclesDoNotRecreateWindowDuringEndpointNoise() {
        val stop=OpenLatch()
        val gate=ScreenMotion()
        var now=1L
        repeat(100) {
            for (raw in trace+listOf(169,170,168,165,172,180,166)) {
                gate.sample(stop.resolve(raw.toFloat()),++now)
                assertEquals(raw<165,gate.wantsFrame(now))
            }
            assertTrue(gate.sample(stop.resolve(164f),++now))
            assertTrue(gate.wantsFrame(now+5000))
            now+=6000
        }
    }
    @Test fun motionBeforeEndpointStillHolds() {
        val stop=OpenLatch()
        val gate=ScreenMotion()
        for (v in listOf(107f,149f,161f,165f,169f)) {
            gate.sample(stop.resolve(v),10)
            assertEquals(v,gate.heldAngle(90000)!!,0f)
        }
        gate.sample(stop.resolve(170f),90001)
        assertFalse(gate.wantsFrame(90001))
    }
    @Test fun pausedFinalSampleDoesNotRestartPulseOrCapture() {
        val pause=DisplayPause()
        pause.begin(200,161f)
        pause.remember(172f,250)
        assertEquals(ContinueEffect.NONE,afterSwitch(400,false,true,pause.resume(600)))
        assertEquals(180f,renderAngle(172f),0f)
    }
    @Test fun foldLineIsCenteredInAllRotationsOnOddAndEvenDisplays() {
        repeat(25) {
            for ((w,h) in listOf(1845 to 2048,1968 to 2184,1080 to 2520)) {
                for (rot in 0..3) {
                    val sideways=FoldLightCurve.horizontal(rot)
                    assertEquals(rot%2==1,sideways)
                    val width=if (sideways) h else w
                    val height=if (sideways) w else h
                    val center=FoldLightCurve.hingeCenter(if (sideways) height else width)
                    assertEquals(w/2f,center,0f)
                    if (w==1845) assertEquals(922.5f,center,0f)
                }
            }
        }
    }
}
