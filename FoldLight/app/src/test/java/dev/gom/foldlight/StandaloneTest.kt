package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class StandaloneTest {
    private val tick=20_000_000L
    @Test fun gyroAloneCannotShowCapture() {
        val h=HingeEstimate()
        h.hinge(180f,tick)
        repeat(1200) { assertNull(h.gyro((it+2)*tick,0f,1f,0f)) }
        assertEquals(Pose(0f),h.hinge(0f,1300*tick))
        assertNull(h.gyro(1301*tick,0f,-2f,0f))
    }
    @Test fun hingeAnchorsWinAfterReversal() {
        for (sign in listOf(-1f,1f)) {
            val h=HingeEstimate()
            h.hinge(0f,0)
            h.gyro(tick,0f,sign,0f)
            val a=h.hinge(90f,2*tick)!!
            assertTrue(a.estimated)
            assertEquals(47f,a.degrees,0f)
            val b=h.gyro(3*tick,0f,sign,0f)!!
            assertTrue(b.degrees>a.degrees)
            val c=h.gyro(4*tick,0f,-sign,0f)!!
            assertTrue(c.degrees<b.degrees)
            assertEquals(Pose(180f),h.hinge(180f,5*tick))
            assertNull(h.gyro(6*tick,0f,sign,0f))
        }
    }
    @Test fun closingTurnsAndStops() {
        val h=HingeEstimate()
        h.hinge(180f,0)
        h.gyro(tick,0f,-1f,0f)
        val a=h.hinge(90f,tick)!!
        val b=h.gyro(2*tick,0f,-1f,0f)!!
        assertTrue(b.degrees<a.degrees)
        repeat(1000){ assertNull(h.gyro((it+3)*tick,0f,.005f,0f)) }
        assertNull(h.hinge(90f,1003*tick))
        assertTrue(h.gyro(1004*tick,0f,1f,0f)!!.degrees>b.degrees)
    }
    @Test fun exactMeasurementsOverrideGyroForRestOfSession() {
        val h=HingeEstimate()
        h.hinge(0f,0)
        h.gyro(tick,0f,1f,0f)
        assertEquals(Pose(35f),h.hinge(35f,tick))
        assertEquals(Pose(90f),h.hinge(90f,2*tick))
        assertNull(h.gyro(3*tick,0f,1f,0f))
        assertEquals(Pose(125f),h.hinge(125f,4*tick))
    }
    @Test fun noEstimateForUnrelatedRotationOrStaleVelocity() {
        val h=HingeEstimate()
        h.hinge(180f,0)
        h.gyro(tick,0f,1f,0f)
        h.gyro(11*tick,3f,.5f,3f)
        assertEquals(Pose(90f),h.hinge(90f,12*tick))
        assertNull(h.hinge(Float.NaN,13*tick))
        assertNull(h.hinge(180f,10*tick))
    }
    @Test fun estimatesNeverInventAnEndpoint() {
        val h=HingeEstimate()
        h.hinge(0f,0)
        h.gyro(tick,0f,1f,0f)
        h.hinge(90f,tick)
        repeat(1000) {
            val v=h.gyro((it+2)*tick,0f,if (it<500) 2f else -2f,0f)
            if(v!=null) assertTrue(v.estimated && intermediate(v.degrees))
        }
        assertNull(h.gyro(2000*tick,0f,1f,0f))
    }
    @Test fun screenshotLimitAndRetry() {
        val rule=FrameThrottle()
        assertEquals(0L,rule.delay(100))
        rule.start(100)
        assertEquals(260L,rule.delay(200))
        assertEquals(0L,rule.delay(460))
        rule.rejected(500)
        assertEquals(1L,rule.delay(999))
        assertEquals(0L,rule.delay(1000))
    }
    @Test fun rejectsWrongPanelAndOrientation() {
        assertTrue(sameAspect(1845,2048,1968,2184))
        assertFalse(sameAspect(2184,1968,1968,2184))
        assertFalse(sameAspect(1080,2520,1968,2184))
        assertFalse(sameAspect(0,0,0,0))
    }
}
