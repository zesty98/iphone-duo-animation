package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class LocalDimTest {
    private fun frame(a:Float,c:Boolean=false,u:Float=1f)=Frame(if(c)1080 else 1845,2048,a,
        if(c)0 else 1,0,entry=u,viewModel=FoldLightCurve.LEAF)
    private fun dim(f:Frame,d:Float=1f)=EdgeMask.dim(EdgeMask.amount(d,f.strength),f.shade)

    @Test fun noDimmingOutsideFocusMask() {
        for(c in listOf(false,true)) for(a in 0..180) {
            val f=frame(a.toFloat(),c)
            val m=FloatArray(97)
            EdgeMask.fill(m,f.strength)
            assertEquals(0f,dim(f,0f),0f)
            for ((j,v) in m.withIndex()) {
                if(v==0f) assertEquals(0f,EdgeMask.dim(v,f.shade),0f)
                assertEquals(dim(f,j/96f),EdgeMask.dim(v,f.shade),0f)
            }
        }
    }
    @Test fun endpoints() {
        for(a in 170..180) assertEquals(0f,dim(frame(a.toFloat())),0f)
        for(a in 0..3) assertEquals(0f,dim(frame(a.toFloat(),true)),0f)
        assertEquals(.92f,dim(frame(0f)),.0001f)
    }
    @Test fun blurLeadsLightOnBothPanels() {
        for(f in listOf(frame(150f),frame(13f,true))) {
            assertTrue(f.strength>.05f)
            assertEquals(0f,dim(f),0f)
        }
    }
    @Test fun innerDoesNotBrightenBelowNinety() {
        for(pos in 1..96) {
            var last=0f
            for(a in 180 downTo 0) {
                val next=dim(frame(a.toFloat()),pos/96f)
                assertTrue(next>=last-.000001f)
                last=next
            }
        }
        assertEquals(frame(90f).strength,frame(45f).strength,0f)
        assertTrue(dim(frame(45f))==dim(frame(90f)))
    }
    @Test fun coverRestoresLightBeforeFocus() {
        var last=0f
        for(a in 0..90) {
            val next=dim(frame(a.toFloat(),true))
            assertTrue(next>=last-.000001f)
            last=next
        }
        assertTrue(dim(frame(65f,true))>dim(frame(52f,true)))
        assertEquals(frame(65f,true).strength,frame(52f,true).strength,0f)
    }
    @Test fun edgeOnHasOneLook() {
        for(i in 0..96) assertEquals(dim(frame(90f),i/96f),dim(frame(90f,true),i/96f),0f)
    }
    @Test fun firstHandoffFrameAndRelease() {
        for(c in listOf(false,true)) for(a in listOf(6f,25f,71f,90f)) {
            val prev=frame(a,c)
            val link=LeafLink().apply { frame(prev) }
            val next=frame(a,!c,0f).copy(origin=link.last)
            assertEquals(dim(prev),dim(next),0f)
            assertEquals(dim(frame(a,!c)),dim(next.copy(entry=1f)),0f)
        }
    }
    @Test fun reversalWithoutTemporalDrift() {
        val poses=(0..180).map { frame(it.toFloat()) }
        assertEquals(poses.map {dim(it)},poses.reversed().map {dim(it)}.reversed())
    }
    @Test fun smoothLightAndNoOvershoot() {
        for(c in listOf(false,true)) {
            var prev=dim(frame(0f,c))
            for(i in 1..1800) {
                val v=dim(frame(i*.1f,c))
                assertTrue(v in 0f.. .92f)
                assertTrue(kotlin.math.abs(v-prev)<.005f)
                prev=v
            }
        }
    }
}
