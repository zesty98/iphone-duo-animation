package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class RecoveryTest {
    private val h=HingeEstimate()
    private var now=0L
    private fun time():Long { now+=20_000_000L; return now }
    private fun g(y:Float)=h.gyro(time(),0f,y,0f)
    private fun raw(a:Float)=h.hinge(a,time())

    @Test fun lateMotionInBothDirectionsAcrossSuccessiveFolds() {
        repeat(120) { i ->
            val opening=i%2==0
            val sign=if (i%4<2) -1f else 1f
            raw(if (opening) 0f else 180f)
            repeat(15) { g(.005f) }
            assertEquals(Pose(90f),raw(90f))
            val moving=(1..24).mapNotNull { g(sign*.6f) }
            assertTrue(moving.size>=20 && moving.all { it.estimated })
            val held=moving.last().degrees
            assertTrue(if (opening) held>110f else held<70f)
            repeat(75) { assertNull(g(.003f)) }
            val back=(1..18).mapNotNull { g(-sign*.6f) }.last().degrees
            assertTrue(if (opening) back<held-10f else back>held+10f)
        }
    }

    @Test fun duplicateHingeDoesNotClearCandidate() {
        raw(180f); raw(90f)
        assertNull(g(-1f))
        assertNull(raw(90f))
        assertTrue(g(-1f)!!.degrees<90f)
    }

    @Test fun weakSustainedSignalTracks() {
        raw(0f); raw(90f)
        assertTrue((1..80).mapNotNull { g(.032f) }.last().degrees>94f)
    }

    @Test fun noisyAndCrossAxisSamplesDoNotArm() {
        raw(180f); raw(90f)
        repeat(200) {
            assertNull(g(if (it%2==0) .09f else -.09f))
            assertNull(h.gyro(time(),1f,.3f,1f))
        }
        assertNull(g(1f))
        assertTrue(g(1f)!!.degrees<90f)
    }

    @Test fun ignoreGapAndResumeWithoutJump() {
        raw(0f); g(.8f); raw(90f)
        val a=g(1f)!!
        now+=9_000_000_000L
        assertNull(g(-1f))
        val b=g(-1f)!!
        assertTrue(a.degrees-b.degrees in 1f..3f)
        assertEquals(Pose(172f),raw(172f))
        assertNull(g(-1f))
    }

    @Test fun fineMeasurementDoesNotDisableNextCoarseCycle() {
        raw(0f); raw(70f); raw(90f)
        repeat(20) { assertNull(g(1f)) }
        raw(180f); raw(90f)
        g(-1f)
        assertTrue(g(-1f)!!.estimated)
        assertEquals(Pose(68f),raw(68f))
    }

    @Test fun startupAtHalfOpenCanResume() {
        raw(90f)
        repeat(50) { assertNull(g(.002f)) }
        g(.6f)
        assertTrue(g(.6f)!!.estimated)
    }

    @Test fun retainLastGestureSummaryAndResetOnNextMotion() {
        val stats=GestureStats()
        assertEquals("HINGE_SENSOR",stats.record(Pose(90f)))
        assertEquals("GYRO_RESUME",stats.record(Pose(87f,true)))
        assertNull(stats.record(Pose(70f,true)))
        stats.record(Pose(180f))
        assertTrue(stats.summary().contains("70° ~ 90°"))
        assertTrue(stats.summary().contains("추정 2회"))
        stats.record(Pose(90f))
        assertTrue(stats.summary().contains("추정 0회"))
    }

    @Test fun panelBlurPeaksAtMiddleAndClearsAtEndpoints() {
        fun blur(i:Int)=FoldLightCurve.panelStrength(i.toFloat())
        assertEquals(0f,blur(0),0f)
        assertEquals(0f,blur(180),0f)
        assertEquals(.36f,blur(90),0f)
        for (i in 0 until 90) {
            assertTrue(blur(i)<blur(i+1))
            assertTrue(blur(180-i)<blur(179-i))
            if (i>0) assertTrue(blur(i)>blur(180-i))
        }
    }
}
