package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class ScreenMotionTest {
    @Test fun endpoints() {
        val g=ScreenMotion()
        for (a in listOf(0f,174f,176f,180f)) {
            g.sample(a,1234)
            assertFalse(g.wantsFrame(1234))
        }
    }
    @Test fun pauseAndReverse() {
        val g=ScreenMotion()
        g.sample(85f,550)
        assertTrue(g.wantsFrame(550))
        assertFalse(g.sample(85f,910))
        assertTrue(g.wantsFrame(1180))
        assertTrue(g.sample(79f,1300))
        assertTrue(g.wantsFrame(1300))
        g.sample(0f,1500)
        assertFalse(g.wantsFrame(1500))
    }
    @Test fun ignoreInitialAndBadReadings() {
        val g=ScreenMotion()
        g.sample(90f,1200,true)
        assertFalse(g.wantsFrame(1200))
        assertFalse(g.sample(Float.NaN,1220))
        assertFalse(g.sample(181f,1300))
        assertTrue(g.sample(108f,1480))
    }
    @Test fun dismissSuppressesFollowup() {
        val g=ScreenMotion()
        g.sample(86f,0)
        g.dismiss(50)
        assertFalse(g.sample(94f,60))
        assertFalse(g.wantsFrame(400))
        assertTrue(g.sample(105f,1200))
    }
    @Test fun stoppedHingeHasNoCaptureOrLiveDeadline() {
        val gate=ScreenMotion()
        gate.sample(180f,0,true)
        var time=100L
        for (deg in listOf(135f,90f,50f,90f,132f)) {
            assertTrue(gate.sample(deg,time))
            for (delay in listOf(620L,625L,880L,1080L,5000L,60000L,3600000L)) {
                assertTrue(gate.wantsFrame(time+delay))
                assertEquals(1f,FoldLightCurve.liveOpacity(renderAngle(deg),delay),0f)
            }
            time+=3600100L
        }
    }
    @Test fun idleThenReverseStartsAtHeldPose() {
        val gate=ScreenMotion()
        val motion=Motion(180f)
        gate.sample(180f,0,true)
        assertTrue(gate.sample(90f,30))
        motion.track(90f)
        repeat(80) { motion.step(1f/120) }
        assertFalse(motion.step(.016f))
        assertEquals(90f,motion.value,0f)
        assertFalse(gate.sample(90f,10000))
        assertFalse(gate.sample(90.1f,14000))
        assertTrue(gate.wantsFrame(15000))
        assertTrue(gate.sample(123f,16000))
        motion.track(123f)
        assertEquals(90f,motion.value,0f)
        assertTrue(motion.step(.016f))
        assertTrue(motion.value in 90.01f..122.99f)
    }
    @Test fun bothEndpointsReleaseAfterLongHoldEvenForSmallSteps() {
        for ((middle,end) in listOf(0.3f to 0f,169.8f to 170f)) {
            val gate=ScreenMotion()
            assertTrue(gate.sample(middle,10))
            assertTrue(gate.wantsFrame(30000))
            assertEquals(1f,FoldLightCurve.liveOpacity(renderAngle(middle),30000),0f)
            assertTrue(gate.sample(end,30001))
            assertFalse(gate.wantsFrame(30002))
            assertEquals(0f,FoldLightCurve.liveOpacity(renderAngle(end),310),0f)
        }
    }
    @Test fun blockedSamplesAndDisconnectCannotRearmHold() {
        val g=ScreenMotion()
        g.sample(80f,0)
        g.dismiss(20000)
        assertFalse(g.sample(100f,20100))
        assertFalse(g.wantsFrame(21500))
        assertTrue(g.sample(105f,22000))
        g.reset()
        assertFalse(g.wantsFrame(50000))
        assertFalse(g.sample(105f,51000,true))
        assertFalse(g.wantsFrame(52000))
    }
    @Test fun delayedBaselineCannotDisplaceHoldButCanReleaseIt() {
        val g=ScreenMotion()
        g.sample(90f,10)
        assertFalse(g.sample(121f,10100,true))
        assertTrue(g.wantsFrame(10200))
        assertTrue(g.sample(176f,10300,true))
        assertFalse(g.wantsFrame(10400))
    }
    @Test fun sizeFollowsDisplay() {
        assertEquals(ShotSize(720,1440),shotSize(1080,2160))
        assertEquals(ShotSize(1440,720),shotSize(2160,1080))
        assertEquals(ShotSize(1080,1200),shotSize(1080,1200))
        assertEquals(1440,shotSize(1968,2184).height)
    }

    @Test fun fold7ReportedStopAt107KeepsOneCapture() {
        val gate=ScreenMotion()
        val panel=CaptureLayout(panelOf(1968,2184,0))
        val motion=Motion(180f)
        var newWindows=0
        var showing=false
        var time=0L
        for (angle in listOf(164f,152f,141f,131f,130f,120f,118f,110f,107f)) {
            time+=85
            assertTrue(gate.sample(angle,time))
            if (!showing) newWindows++
            showing=gate.wantsFrame(time)
            motion.track(renderAngle(angle))
            repeat(9) { motion.step(1f/120f) }
            val w=if (angle==120f || angle==110f) 1900 else 1968
            assertEquals(PanelChange.KEEP,panel.observe(panelOf(w,2184,0),time))
            assertTrue(showing)
        }
        repeat(90) { motion.step(1f/120f) }
        assertEquals(1,newWindows)
        assertEquals(107f,gate.heldAngle(time+60000)!!,0f)
        assertEquals(107f,motion.value,0f)
        gate.sample(176f,time+60100)
        assertFalse(gate.wantsFrame(time+60200))
    }
    @Test fun transientShapeNeverDiscardsTheCapturedFrame() {
        val inner=panelOf(1968,2184,0)
        val panel=CaptureLayout(inner)
        val cover=panelOf(1080,2520,0)
        assertEquals(PanelChange.CONFIRM,panel.observe(cover,0))
        assertEquals(PanelChange.KEEP,panel.observe(inner,40))
        assertEquals(PanelChange.KEEP,panel.observe(inner,110))
        assertEquals(PanelChange.CONFIRM,panel.observe(cover,190))
        assertEquals(PanelChange.SWITCH,panel.observe(cover,280))
        assertEquals(PanelChange.KEEP,panel.observe(cover,380))
    }
    @Test fun rotationRebuildsExactlyOnce() {
        val panel=CaptureLayout(panelOf(1968,2184,0))
        val rotated=panelOf(2184,1968,1)
        assertEquals(PanelChange.CONFIRM,panel.observe(rotated,20))
        assertEquals(PanelChange.ROTATE,panel.observe(rotated,125))
        assertEquals(PanelChange.KEEP,panel.observe(rotated,275))
    }
    @Test fun gripDuringMotionDoesNotReleaseHold() {
        assertFalse(canCloseCapture(false,true,60))
        assertTrue(canCloseCapture(false,true,550))
        assertTrue(canCloseCapture(true,true,30))
    }
}
