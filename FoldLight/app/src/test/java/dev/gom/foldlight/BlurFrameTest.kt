package dev.gom.foldlight

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class BlurFrameTest {
    private fun frame(a:Float,entry:Float=1f)=Frame(1845,2048,a,1,0,holdClosed=true,entry=entry)
    @Test fun closingAndOpeningKeyframes() {
        val pairs=listOf(180f to 0f,150f to .09333f,90f to .36f,60f to .27315f,
            30f to .11185f,10f to .03649f,5f to .02799f,1f to .02512f,0f to .025f)
        val gate=ScreenMotion()
        var now=0L
        for ((hinge,expected) in pairs+pairs.reversed()) {
            gate.sample(hinge,++now,innerReady=true)
            repeat(90){ gate.motion.step(1f/60) }
            assertEquals(expected,frame(gate.motion.value).strength,.0001f)
            assertEquals(hinge!=180f,gate.wantsFrame(now))
        }
    }
    @Test fun sameBlurOnAllPanelsAndOrientations() {
        for(i in 0..180) for(r in 0..3) for(mode in 0..1) {
            val a=frame(i.toFloat())
            val b=a.copy(mode=mode,rotation=r,width=840,height=756)
            assertEquals(a.strength,b.strength,0f)
        }
    }
    @Test fun largeGestureTraversesMidpoint() {
        val m=Motion(135f,true)
        m.track(45f)
        var peak=0f
        repeat(120){
            m.step(1f/120f)
            peak=maxOf(peak,frame(m.value).strength)
        }
        assertTrue(peak>.359f)
        assertEquals(.1925f,frame(m.value).strength,.0001f)
    }
    @Test fun angleIsNotRemappedTwiceNearLimits() {
        for(deg in listOf(4f,5f,8f,16f,150f,161f,164f,169f)) assertEquals(deg,screenHinge(deg),0f)
        assertEquals(180f,screenHinge(172f),0f)
    }
    @Test fun heldFrameKeepsBlurWhenMovementStops() {
        val g=ScreenMotion()
        for(a in listOf(124f,90f,56f,90f,124f)) {
            g.sample(a,100)
            repeat(100){g.motion.step(1f/60)}
            val before=frame(g.motion.value)
            repeat(300){assertFalse(g.motion.step(1f/60))}
            assertEquals(before,frame(g.motion.value))
            assertEquals(a,g.heldAngle(45000)!!,0f)
        }
    }
    @Test fun noBlurJumpsNearEndpoints() {
        var prior=frame(0f).strength
        for(i in 1..1800) {
            val value=frame(i*.1f).strength
            assertTrue(value in 0f.. .36f)
            assertTrue(abs(prior-value)<.00061f)
            prior=value
        }
    }
    @Test fun badgeMirrorsSubmittedStrength() {
        assertEquals(0,FoldLightCurve.percent(frame(90f,0f).strength))
        assertEquals(18,FoldLightCurve.percent(frame(90f,.5f).strength))
        assertEquals(36,FoldLightCurve.percent(frame(90f).strength))
        assertEquals(4,FoldLightCurve.percent(frame(10f).strength))
    }
    @Test fun recordsActualPeakIncludingEntry() {
        val frames=FrameRange()
        for(a in listOf(150f,120f,90f,60f,30f)) frames.submit(a,frame(a,.5f).strength)
        assertTrue(frames.summary().contains("최대 블러 18%"))
    }
}
