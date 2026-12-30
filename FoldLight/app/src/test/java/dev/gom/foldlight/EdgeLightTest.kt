package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class EdgeLightTest {
    private fun frame(a:Float,mode:Int=1)=Frame(1845,2048,a,mode,0,viewModel=FoldLightCurve.LEAF)
    @Test fun closureContinuesAfterFocusSaturates() {
        var prev=0f
        for (i in 1800 downTo 0) {
            val x=frame(i/10f)
            assertTrue(x.shade in prev..1f)
            assertTrue(x.shade-prev<.0031f)
            assertEquals(x.copy(entry=.5f).shade,x.shade/4,0f)
            prev=x.shade
        }
        assertEquals(1f,prev,0f)
        assertEquals(frame(10f).strength,frame(90f).strength,0f)
    }
    @Test fun flatAndClosedCoverAreClear() {
        for(i in 170..180) assertEquals(0f,frame(i.toFloat()).shade,0f)
        for(i in 0..3) assertEquals(0f,frame(i.toFloat(),0).shade,0f)
        assertEquals(0f,frame(90f).copy(entry=0f).shade,0f)
        for (m in 0..2) assertEquals(0f,frame(90f).copy(viewModel=m).shade,0f)
    }
    @Test fun reversalHasNoDirectionState() {
        val poses=listOf(180f,150f,135f,90f,74f,40f,5f)
        assertEquals(poses.map{frame(it)},poses.reversed().map{frame(it)}.reversed())
        assertTrue(poses.map{frame(it).shade}.zipWithNext().all{it.second>=it.first})
    }
}
