package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class NearCloseTest {
    @Test fun lastPositiveAnglesStayVisibleAndCanReverse() {
        val gate=ScreenMotion()
        gate.sample(180f,1,true)
        for(a in listOf(90f,25f,14f,12f,10f,8f,5f,3f,2f,1f,.1f,2f,10f,45f,90f)) {
            assertTrue(gate.sample(a,20))
            repeat(120){ gate.motion.step(1f/60) }
            assertEquals(a,gate.motion.value,.001f)
            assertTrue(gate.wantsFrame(900000L))
            assertTrue(FoldLightCurve.panelStrength(gate.motion.value)>=.025f)
            assertTrue(FoldLightCurve.panelStrength(gate.motion.value)<=.36f)
        }
    }
    @Test fun earlyZeroHoldsUntilPanelChangesEvenAfterLongStop() {
        val g=ScreenMotion()
        g.sample(14f,1)
        assertTrue(g.sample(0f,20,innerReady=true))
        repeat(100){g.motion.step(.016f)}
        assertEquals(0f,g.motion.value,0f)
        assertTrue(g.holdingClosed && g.wantsFrame(5000000))
        assertEquals(.025f,FoldLightCurve.panelStrength(g.motion.value,g.holdingClosed),.0001f)
        assertFalse(g.sample(0f,5000010,innerReady=true))
        assertTrue(g.sample(0f,5000020,innerReady=false))
        assertFalse(g.wantsFrame(5000030))
        assertFalse(g.holdingClosed)
        assertEquals(0f,FoldLightCurve.panelStrength(0f,g.holdingClosed),0f)
    }
    @Test fun zeroAloneCanNeverStartCapture() {
        val g=ScreenMotion()
        g.sample(0f,1,true,true)
        repeat(60) { g.sample(0f,it+2L,innerReady=true) }
        assertFalse(g.holdingClosed || g.wantsFrame(5000))
        g.sample(180f,6000)
        g.sample(0f,6010,innerReady=true)
        assertFalse(g.wantsFrame(8000))
    }
    @Test fun reopeningAndFlatRecoveryFromEarlyZero() {
        val g=ScreenMotion()
        repeat(100) {
            g.sample(22f,100)
            g.sample(0f,200,innerReady=true)
            assertTrue(g.holdingClosed)
            if (it%2==0) {
                g.sample(47f,300)
                assertFalse(g.holdingClosed)
                assertTrue(g.wantsFrame(400))
            }
            assertTrue(g.sample(172f,500))
            assertFalse(g.wantsFrame(500))
            assertEquals(180f,g.motion.value,0f)
        }
    }
    @Test fun clearOnLockOrManualDismiss() {
        val g=ScreenMotion()
        val p=DisplayPause()
        g.sample(8f,2);g.sample(0f,10,innerReady=true)
        p.begin(20,g.heldAngle(20))
        p.lock()
        g.reset()
        assertFalse(g.holdingClosed)
        assertNull(p.resume(80))
        g.sample(5f,200);g.sample(0f,240,innerReady=true)
        g.dismiss(900)
        g.sample(0f,2200,innerReady=true)
        assertFalse(g.wantsFrame(2300))
    }
    @Test fun gyroGoesPastTwelveAndNeverSignalsClosed() {
        val h=HingeEstimate(singleSide=true)
        var t=1_000_000_000L
        h.hinge(180f,t)
        fun step(y:Float):Pose? {
            t+=20_000_000L
            return h.gyro(t,0f,y,0f)
        }
        step(-1f)
        h.hinge(90f,t)
        val samples=(1..200).mapNotNull {step(-.87266463f)}
        assertTrue(samples.any{it.degrees in 8f..10f})
        assertEquals(1f,samples.last().degrees,0f)
        assertTrue(samples.all{it.estimated && it.degrees>0f})
        assertTrue(step(.87266463f)!!.degrees>1f)
        assertEquals(Pose(0f),h.hinge(0f,t+1))
    }
    @Test fun gentleOpeningEnd() {
        for (i in 1..89) {
            val a=i.toFloat()
            val x=a/90f
            assertEquals(.36f*x*x*(3f-2f*x),FoldLightCurve.panelStrength(180-a),.0001f)
        }
        assertEquals(0f,FoldLightCurve.panelStrength(180f,true),0f)
        assertEquals(.36f,FoldLightCurve.panelStrength(90f),0f)
    }
}
