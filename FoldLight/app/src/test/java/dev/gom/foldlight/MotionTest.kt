package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class MotionTest {
    @Test fun coarseEventsDoNotSnap() {
        val m=Motion(0f)
        m.aim(90f)
        assertTrue(m.step(.016f))
        assertTrue(m.value in 1f..30f)
        repeat(120) { m.step(1f/120f) }
        assertEquals(90f,m.value,0f)
        assertFalse(m.step(.016f))
    }
    @Test fun canReverseAtAnyFrame() {
        val m=Motion(0f)
        m.aim(180f)
        repeat(10) { m.step(1f/60f) }
        val prev=m.value
        m.aim(0f)
        m.step(.01f)
        assertTrue(m.value<prev)
        repeat(80) {m.step(.016f)}
        assertEquals(0f,m.value,0f)
    }
    @Test fun neverLeavesHingeRange() {
        val m=Motion(4f)
        m.aim(Float.NaN)
        assertEquals(4f,m.target,0f)
        m.aim(192f,true)
        assertEquals(180f,m.value,0f)
        m.aim(-2f,true)
        assertEquals(0f,m.value,0f)
    }
    @Test fun independentOfRefreshRate() {
        val a=Motion(5f)
        val b=Motion(5f)
        a.aim(110f)
        b.aim(110f)
        repeat(12){a.step(1f/60f);b.step(1f/120f);b.step(1f/120f)}
        assertEquals(a.value,b.value,.001f)
    }
    @Test fun detectsBothOrientations() {
        assertTrue(isCover(968,2376))
        assertTrue(isCover(2376,968))
        assertFalse(isCover(1968,2184))
        assertFalse(isCover(2184,1968))
    }

    @Test fun doNotAutoFinishWhenSensorStopsHalfway() {
        val m=Motion(60f)
        handoff(m,false,105f)
        repeat(60) {m.step(1f/60f)}
        assertEquals(105f,m.value,0f)
    }
    @Test fun missingSamplesStillRevealActiveSurface() {
        val m=Motion(0f)
        handoff(m,false,null)
        assertTrue(m.value in 90f..100f)
        repeat(60) {m.step(1f/60f)}
        assertEquals(180f,m.value,0f)
        handoff(m,true,null)
        repeat(60) {m.step(1f/60f)}
        assertEquals(0f,m.value,0f)
    }
    @Test fun calibratedPreviewIsMonotone() {
        val path=java.io.File("src/main/assets/opening.csv")
        val o=Opening(path.readLines())
        assertEquals(0f,o.sample(0f),.001f)
        assertEquals(90f,o.sample(4f),.001f)
        assertEquals(180f,o.sample(9f),.001f)
        for(i in 0..539) assertTrue(o.sample(i/60f) <= o.sample((i+1)/60f))
    }
}
