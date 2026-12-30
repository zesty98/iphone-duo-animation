package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class RepeatWindowTest {
    @Test fun secondFoldAdvancesEvenWithMissingPresentationFeedback() {
        val g=ScreenMotion()
        g.sample(180f,0,true)
        var time=0L
        // Synthetic traces span the measured ranges in the user's report.
        repeat(100) {
            for (closing in listOf(true,false)) {
                val clock=FrameStartup()
                val id=clock.bind()
                val n=if (closing) 45 else 24
                val from=if (closing) 164f else 47f
                val to=if (closing) 73f else 142f
                val origin=if (closing) 180f else 0f
                var peak=0f
                repeat(n) { i ->
                    time+=16
                    g.sample(from+(to-from)*i/(n-1),time)
                    if (i==2 && it%2==0) assertTrue(clock.swap(id))
                    clock.tick(g.motion,.016f)
                    val f=Frame(1845,2048,g.motion.value,1,0,entry=clock.entry,viewModel=FoldLightCurve.LEAF)
                    assertEquals(0f,f.tilt,0f)
                    peak=maxOf(peak,f.strength)
                    if (i==12) assertNotEquals(origin,g.motion.value)
                }
                assertTrue(peak>.2f)
                assertEquals(it%2==0,clock.presented)
                repeat(60) { clock.tick(g.motion,.016f) }
                assertEquals(to,g.motion.value,.01f)
                clock.detach()
                g.sample(if(closing) 0f else 180f,++time)
                assertFalse(g.wantsFrame(time))
            }
        }
    }
    @Test fun staleSwapIsIgnoredEvenAfterSurfaceRecreation() {
        val clock=FrameStartup()
        val first=clock.bind()
        clock.detach()
        assertFalse(clock.swap(first))
        val next=clock.bind()
        assertFalse(clock.swap(first))
        assertFalse(clock.presented)
        assertTrue(clock.swap(next))
        assertFalse(clock.swap(next))
        assertTrue(clock.presented)
    }
    @Test fun retryIsLimitedAndNextGestureIsIndependent() {
        val retry=WindowRetry()
        repeat(200) {
            retry.reset()
            assertTrue(retry.take())
            repeat(45) { assertFalse(retry.take()) }
        }
    }
    @Test fun dismissDoesNotSuppressNextFoldAfterEndpoint() {
        val g=ScreenMotion()
        for (end in listOf(0f,180f)) {
            g.reset()
            g.sample(95f,200)
            g.dismiss(630)
            assertFalse(g.sample(98f,700))
            g.sample(end,850)
            assertTrue(g.sample(145f,980))
            g.sample(90f,1190)
            assertTrue(g.wantsFrame(1900))
        }
    }
    @Test fun holdZeroAndReopenWithoutNewCapture() {
        val g=ScreenMotion()
        val c=FrameStartup()
        val id=c.bind()
        g.sample(180f,0,true)
        g.sample(73f,10)
        repeat(60) { c.tick(g.motion,.016f) }
        g.sample(0f,1200,innerReady=true)
        repeat(60) { c.tick(g.motion,.016f) }
        assertTrue(g.holdingClosed)
        assertTrue(c.swap(id))
        g.sample(47f,2200)
        repeat(60) { c.tick(g.motion,.016f) }
        assertEquals(47f,g.motion.value,.001f)
        assertFalse(c.tick(g.motion,.016f))
        assertTrue(c.presented)
    }
}
