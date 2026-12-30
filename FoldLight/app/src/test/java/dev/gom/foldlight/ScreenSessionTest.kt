package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class ScreenSessionTest {
    @Test fun lockAndDisplayOffHaveDifferentReasons() {
        assertEquals(DisplayAccess.READY,displayAccess(true,false,true,true))
        assertEquals(DisplayAccess.PERMISSION,displayAccess(false,false,true,true))
        assertEquals(DisplayAccess.KEYGUARD,displayAccess(true,true,false,false))
        assertEquals(DisplayAccess.NON_INTERACTIVE,displayAccess(true,false,false,true))
        assertEquals(DisplayAccess.PANEL_OFF,displayAccess(true,false,true,false))
    }
    @Test fun interruptionAloneDoesNotInvalidateProjection() {
        val state=DisplayPause()
        state.begin(9387)
        state.remember(113f,9410)
        state.begin(9526)
        assertTrue(state.paused)
        assertEquals(113f,state.resume(9650)!!,0f)
        assertFalse(state.paused)
        assertNull(state.resume(9680))
    }
    @Test fun noReplayAfterLongLock() {
        val state=DisplayPause()
        state.begin(500)
        state.remember(149f,3460)
        assertNull(state.resume(3500))
        state.begin(4000)
        state.remember(96f,4100)
        assertEquals(96f,state.resume(4600)!!,0f)
    }
    @Test fun latestEndpointWinsDuringSwitch() {
        val state=DisplayPause()
        state.begin(500)
        state.remember(125f,530)
        state.remember(176f,750)
        assertEquals(180f,renderAngle(state.resume(800)!!),0f)
    }
    @Test fun interruptedTestAndGestureAreDifferent() {
        assertEquals(ContinueEffect.TEST,afterSwitch(139,true,true,120f))
        assertEquals(ContinueEffect.ANGLE,afterSwitch(139,false,true,120f))
        assertEquals(ContinueEffect.NONE,afterSwitch(139,false,true,176f))
        assertEquals(ContinueEffect.PULSE,afterSwitch(139,false,true,null))
        assertEquals(ContinueEffect.NONE,afterSwitch(139,false,false,null))
    }
    @Test fun disconnectDuringSwitchDropsHeldAngle() {
        val state=DisplayPause()
        state.begin(1000)
        state.remember(95f,1100)
        state.forgetAngle()
        assertNull(state.resume(1160))
    }
    @Test fun stoppedBeforeSwitchResumesWithoutAnotherSensorEvent() {
        val g=ScreenMotion()
        val p=DisplayPause()
        g.sample(89f,800)
        p.begin(1000,g.heldAngle(1000))
        g.reset()
        p.begin(1250,null)
        val angle=p.resume(1550)
        assertEquals(ContinueEffect.ANGLE,afterSwitch(550,false,false,angle))
        assertEquals(89f,angle!!,0f)
        assertTrue(g.sample(angle,1550))
        assertTrue(g.wantsFrame(15000))
    }
    @Test fun lastMeasurementWinsEvenWhenOlderThan350ms() {
        val p=DisplayPause()
        p.begin(1000,89f)
        p.remember(91f,1150)
        assertEquals(91f,p.resume(1550)!!,0f)
    }
    @Test fun realLockClearsAngleAndDoesNotRestoreIt() {
        val p=DisplayPause()
        p.begin(1000,89f)
        p.lock()
        p.remember(115f,1130)
        assertNull(p.resume(1200))
        p.begin(1500,82f)
        assertEquals(82f,p.resume(1650)!!,0f)
    }
    @Test fun endpointsDuringPauseNeverBecomeAHoldOrPulse() {
        for (angle in listOf(0f,170f,172f,174f,180f)) {
            val p=DisplayPause()
            p.begin(1000,90f)
            p.remember(angle,1100)
            assertEquals(ContinueEffect.NONE,afterSwitch(1200,false,true,p.resume(2200)))
        }
    }
    @Test fun interruptedHoldKeepsRawAngleAndRespectsDismissal() {
        val g=ScreenMotion()
        g.sample(168f,12)
        assertEquals(168f,g.heldAngle(8000)!!,0f)
        assertNotEquals(renderAngle(168f),g.heldAngle(8000)!!,0f)
        g.dismiss(8010)
        assertNull(g.heldAngle(12000))
        g.sample(91f,12050)
        g.reset()
        assertNull(g.heldAngle(16000))
    }
    @Test fun longLockCannotTriggerMotionOnUnlock() {
        assertEquals(ContinueEffect.NONE,afterSwitch(2010,true,true,133f))
        assertEquals(ContinueEffect.NONE,afterSwitch(5000,false,true,null))
    }
}
