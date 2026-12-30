package dev.gom.foldlight

import org.junit.Test
import org.junit.Assert.*
import kotlin.math.abs

class BlendTest {
    @Test fun monotonicHoldAndReverse() {
        val m=Motion(20f)
        m.track(100f)
        repeat(12) {
            val old=m.value
            m.step(1f/120)
            assertTrue(m.value>old && m.value<100f)
        }
        m.track(35f)
        repeat(60) {
            val old=m.value
            m.step(1f/120)
            assertTrue(m.value<=old && m.value>=35f)
        }
        assertEquals(35f,m.value,0f)
    }
    @Test fun equivalentTimeAt60And120() {
        val a=Motion(40f)
        val b=Motion(40f)
        for (next in listOf(62f,80f,83f,66f,130f,155f)) {
            a.track(next)
            b.track(next)
            repeat(4) {
                a.step(1f/60)
                b.step(1f/120)
                b.step(1f/120)
                assertTrue(abs(a.value-b.value)<.1f)
            }
        }
    }
    @Test fun panelPulseAndEndStrength() {
        assertEquals(0f,FoldLightCurve.pulse(0),.001f)
        assertEquals(1f,FoldLightCurve.pulse(255),.001f)
        assertEquals(0f,FoldLightCurve.pulse(510),.001f)
        assertEquals(.5f,FoldLightCurve.fade(100),.001f)
        for (a in 0..180) assertEquals(FoldLightCurve.strength(a.toFloat()),FoldLightCurve.strength(180f-a),.001f)
    }
    @Test fun noStopsDuringReportedBurst() {
        val m=Motion(45f)
        for (a in listOf(50f,57f,62f)) {
            m.track(a)
            repeat(10) {
                val old=m.value
                m.step(1f/120)
                assertTrue(m.value>old)
            }
        }
    }
}
