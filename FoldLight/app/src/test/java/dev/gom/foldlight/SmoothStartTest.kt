package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class SmoothStartTest {
    @Test fun coarseStepsStartSlowlyAndNeverOvershoot() {
        for (hz in listOf(60,90,120)) for (start in listOf(0f,180f)) for (target in listOf(47f,90f,157f)) {
            val g=ScreenMotion()
            g.sample(start,1,true)
            g.sample(target,100)
            val m=g.motion
            assertEquals(start,m.value,0f)
            repeat(hz*2) {
                val prev=m.value
                m.step(if (it==4) .29f else 1f/hz)
                assertTrue(abs(m.value-prev)<=if(it==0) .5f else 5.43f)
                assertTrue(abs(m.value-target)<=abs(prev-target))
            }
            assertEquals(target,m.value,0f)
        }
    }
    @Test fun overlayWarmupStartsClear() {
        for(a in listOf(0f,47f,90f,157f)) {
            assertEquals(0f,FoldLightCurve.panelStrength(a,true)*FoldLightCurve.entry(0f),0f)
            assertTrue(FoldLightCurve.panelStrength(a,true)*FoldLightCurve.entry(.016f)<.005f)
        }
        assertEquals(1f,FoldLightCurve.entry(.24f),0f)
        assertEquals(0f,FoldLightCurve.panelStrength(Float.NaN),0f)
    }
    @Test fun reversedMovementResumesFromLastFrame() {
        val m=Motion(0f,true)
        m.track(90f)
        repeat(10){m.step(.016f)}
        val before=m.value
        m.track(5f)
        m.step(.016f)
        assertTrue(m.value in (before-.5f)..before)
        repeat(100){m.step(.016f)}
        assertEquals(5f,m.value,0f)
    }
    @Test fun staleInitialReportNeverShowsMidpointOnFirstFrame() {
        for(a in listOf(47f,157f)) {
            val g=ScreenMotion()
            g.sample(90f,1,true)
            g.sample(a,100)
            assertEquals(if(a<90) 180f else 0f,g.motion.value,0f)
        }
    }
}
