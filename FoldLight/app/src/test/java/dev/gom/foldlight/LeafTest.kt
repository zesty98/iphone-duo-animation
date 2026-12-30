package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class LeafTest {
    private fun frame(a:Float,m:Int=1)=Frame(1845,2048,a,m,0,viewModel=FoldLightCurve.LEAF)
    @Test fun noSecondPlaneTilt() {
        for (a in 0..180) for (mode in 0..1) {
            val f=frame(a.toFloat(),mode)
            assertEquals(0f,f.tilt,0f)
            assertEquals(0f,f.copy(entry=0f).strength,0f)
            assertTrue(f.strength in 0f..1f)
        }
    }
    @Test fun outerScreenTracksBelow45() {
        for(i in 0..3) assertEquals(0f,frame(i.toFloat(),0).strength,0f)
        assertTrue(frame(30f,0).strength>.5f)
        for(i in 4..36) assertTrue(frame(i.toFloat(),0).strength>frame(i-1f,0).strength)
    }
    @Test fun releaseWithoutStep() {
        assertEquals(1f,frame(90f).strength,0f)
        assertTrue(frame(10f).strength==1f)
        for (i in 170..180) assertEquals(0f,frame(i.toFloat()).strength,0f)
        for (i in 1..1800) {
            assertTrue(abs(frame(i*.1f).strength-frame((i-1)*.1f).strength)<.0027f)
        }
    }
    @Test fun holdAndReverse() {
        val g=ScreenMotion()
        for (a in listOf(180f,149f,87f,34f,6f,34f,87f,149f,180f)) {
            g.sample(a,1000L)
            repeat(120) { g.motion.step(1f/60) }
            assertEquals(frame(a),frame(g.motion.value))
            assertEquals(a<170f,g.wantsFrame(60000))
        }
    }
}
