package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class ReferenceCycleTest {
    private fun f(deg:Int,cover:Boolean=false)=Frame(if(cover)1080 else 1845,2048,
        deg.toFloat(),if(cover)0 else 1,0,viewModel=FoldLightCurve.LEAF)
    private fun light(frame:Frame)=1f-EdgeMask.dim(EdgeMask.amount(1f,frame.strength),frame.shade)

    @Test fun innerBlurLeadsAndLightReturnsFirst() {
        assertTrue(f(140).strength>.55f)
        assertEquals(1f,light(f(140)),0f)
        assertEquals(1f,f(114).strength,0f)
        assertTrue(light(f(114)) in .48f.. .54f)
        assertEquals(.08f,light(f(90)),.0001f)
        for (a in 0..90) assertEquals(light(f(90)),light(f(a)),0f)
    }
    @Test fun coverHasItsOwnShorterRange() {
        assertTrue(f(18,true).strength>.4f)
        assertEquals(1f,light(f(18,true)),0f)
        assertEquals(1f,f(36,true).strength,0f)
        assertTrue(light(f(36,true)) in .65f.. .7f)
        assertEquals(.08f,light(f(63,true)),.0001f)
    }
    @Test fun firstCaptureAndHandoffSeparateTheTwoRamps() {
        for(c in listOf(false,true)) {
            val peak=f(90,c)
            val arrive=peak.copy(entry=.5f)
            assertEquals(.75f,arrive.strength,0f)
            assertEquals(.25f,arrive.shade,0f)
            val origin=LeafLink().apply {frame(peak)}.last
            val clear=f(if(c)180 else 0,!c).copy(origin=origin,entry=.5f)
            assertEquals(.75f,clear.strength,0f)
            assertEquals(.25f,clear.shade,0f)
        }
    }
    @Test fun coverTailRecoversLightBeforeFocus() {
        for(ms in 0L..260L) assertTrue(LeafLink.lightRemaining(ms)<=LeafLink.remaining(ms))
        assertEquals(0f,LeafLink.lightRemaining(160),0f)
        assertTrue(LeafLink.remaining(160)>.3f)
        assertEquals(0f,LeafLink.remaining(260),0f)
    }
    @Test fun frontTravelsInwardWithoutMovingTheOtherHalf() {
        for(c in listOf(false,true)) {
            val early=f(if(c)15 else 150,c)
            assertEquals(0f,EdgeMask.amount(.4f,early.strength),0f)
            assertTrue(EdgeMask.amount(.9f,early.strength)>.15f)
            assertTrue(EdgeMask.amount(.4f,f(90,c).strength)>.7f)
            assertEquals(0f,EdgeMask.amount(0f,f(90,c).strength),0f)
        }
    }
}
