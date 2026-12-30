package dev.gom.foldlight

import org.junit.Test
import org.junit.Assert.*

class EdgeRouteTest {
    @Test fun stalledFirstSwapAndAllLaterFolds() {
        val route=EdgeRoute()
        val g=ScreenMotion()
        var now=0L
        g.sample(180f,now,true)
        repeat(100) { cycle ->
            for (opening in listOf(false,true)) {
                val boot=FrameStartup()
                val token=if (!route.canvasOnly) boot.bind() else null
                val count=if (opening) 39 else 70
                var peak=0f
                repeat(count) { i ->
                    now+=16
                    val a=if(opening) 47f+117f*i/(count-1) else 163f-99f*i/(count-1)
                    g.sample(a,now)
                    if(cycle<2 && i==2) boot.swap(token!!)
                    if(cycle==2 && !opening && i==20) route.failed()
                    boot.tick(g.motion,.016f,true)
                    val frame=Frame(1845,2048,g.motion.value,1,0,entry=boot.entry,viewModel=3)
                    if (cycle>=3) {
                        assertNull(token)
                        assertTrue(route.useCanvas(boot.presented))
                    }
                    if (cycle>=2) assertTrue(route.useCanvas(boot.presented))
                    peak=maxOf(peak,frame.strength)
                }
                assertTrue(peak>.6f)
                g.sample(if(opening) 180f else 0f,++now)
                assertFalse(g.wantsFrame(now))
            }
        }
    }
    @Test fun lateSwapCannotDisableFallback() {
        val route=EdgeRoute()
        assertTrue(route.useCanvas(false))
        assertFalse(route.useCanvas(true))
        route.failed()
        assertTrue(route.useCanvas(true))
        assertFalse(EdgeRoute().canvasOnly)
    }
    @Test fun nativeClockHoldsWithoutAnySurface() {
        val c=FrameStartup()
        val m=Motion(180f,true)
        m.track(90f)
        repeat(80){c.tick(m,.016f,true)}
        assertEquals(90f,m.value,.05f)
        assertFalse(c.tick(m,.016f,true))
        assertEquals(1f,c.entry,0f)
        assertFalse(c.presented)
    }
    @Test fun masksNeverMoveIntoFixedHalf() {
        for (i in 0..180) for (cover in listOf(true,false)) {
            val a=i.toFloat()
            val b=FoldLightCurve.leafStrength(a,cover)
            val s=FoldLightCurve.closure(a,cover)
            assertEquals(0f,EdgeMask.amount(0f,b),0f)
            var prev=0f
            for(j in 0..32) {
                val d=j/32f
                val v=EdgeMask.amount(d,b)
                assertTrue(v in prev..1f)
                assertTrue(EdgeMask.dim(v,s) in 0f.. .92f)
                prev=v
            }
        }
    }
    @Test fun earlyGyroTwitchDoesNotInvertTheWholeFold() {
        for (opening in listOf(true,false)) for (side in listOf(-1f,1f)) {
            val h=HingeEstimate(false)
            h.hinge(if (opening) 0f else 180f,0L)
            h.gyro(20000000L,0f,-side,0f)
            h.hinge(90f,40000000L)
            var last=0f
            repeat(38){h.gyro(60000000L+it*20000000L,0f,side,0f)?.let{last=it.degrees}}
            assertTrue(if(opening) last>110f else last<90f)
            val reverse=h.gyro(820000000L,0f,-side,0f)!!
            assertTrue(if(opening) reverse.degrees<last else reverse.degrees>last)
        }
    }
    @Test fun visibleNativeFramesCountSeparately() {
        val meter=FrameRange()
        meter.canvas(90f,1f)
        assertTrue(meter.summary().contains("Canvas 1프레임 · 최대 블러 100%"))
        assertTrue(meter.summary().contains("GL 중간 프레임 없음"))
    }
}
