package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class LeafLinkTest {
    private fun shot(a:Float,c:Boolean,u:Float=1f,prev:LightSample?=null)=
        Frame(if(c) 1080 else 1845,2048,a,if(c) 0 else 1,0,
            viewModel=FoldLightCurve.LEAF,entry=u,origin=prev)
    @Test fun firstFrameInBothDirections() {
        for (cover in listOf(true,false)) for (a in listOf(8f,27f,47f,90f)) {
            val link=LeafLink()
            val from=shot(a,cover)
            link.frame(from)
            val first=shot(a+3,!cover,0f,link.last)
            assertEquals(from.shade,first.shade,0f)
            assertEquals(from.strength,first.strength,0f)
            assertEquals(0f,first.tilt,0f)
            val final=shot(a+3,!cover,1f,link.last)
            assertEquals(shot(a+3,!cover).shade,final.shade,0f)
            assertEquals(shot(a+3,!cover).strength,final.strength,0f)
        }
    }
    @Test fun noJumpAtFirstCoverReading() {
        for(i in 0..3) assertEquals(0f,shot(i.toFloat(),true).shade,0f)
        for(i in 31..350) {
            val diff=shot(i/10f,true).shade-shot((i-1)/10f,true).shade
            assertTrue(diff in 0f..0.004f)
        }
    }
    @Test fun oneTailWhenZeroComesEarly() {
        val l=LeafLink()
        l.active(true)
        l.frame(shot(5f,false))
        l.closed(300)
        assertNull(l.takeCoverTail(310,false))
        assertNotNull(l.takeCoverTail(680,true))
        assertNull(l.takeCoverTail(681,true))
    }
    @Test fun lockSleepOrCoverOnlyCannotReplay() {
        val l=LeafLink()
        l.active(true)
        l.closed(100)
        l.closed(1200)
        assertNull(l.takeCoverTail(1301,true))
        l.active(true)
        l.closed(1400)
        l.reset()
        assertNull(l.takeCoverTail(1410,true))
        l.active(false)
        l.closed(1460)
        assertNull(l.takeCoverTail(1500,true))
    }
    @Test fun fastReversalCancelsTail() {
        val l=LeafLink()
        l.active(true)
        l.frame(shot(15f,false))
        l.closed(300)
        l.active(false)
        assertNull(l.takeCoverTail(330,true))
        assertNull(l.last)
    }
    @Test fun continuousDecay() {
        var v=1f
        for (ms in 0L..300L) {
            val next=LeafLink.remaining(ms)
            assertTrue(v-next in 0f..0.006f)
            v=next
        }
        assertEquals(0f,v,0f)
    }
    @Test fun coarseInputAndRepeatedSwaps() {
        val l=LeafLink()
        repeat(100) {
            l.active(true)
            l.closed(50L)
            assertNotNull(l.takeCoverTail(180L,true))
            l.active(false)
            l.frame(shot(38f,true))
            l.active(true)
            assertEquals(38f,l.last!!.angle,0f)
            l.reset()
        }
    }
    @Test fun shortEntryWorksWithoutSwapReceipt() {
        val b=FrameStartup(2f)
        val m=Motion(30f)
        b.bind()
        repeat(6){ b.tick(m,.016f) }
        assertTrue(b.entry in .8f.. .99f)
        repeat(2){ b.tick(m,.016f) }
        assertEquals(1f,b.entry,0f)
    }
}
