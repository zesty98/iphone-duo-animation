package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class EndpointTest {
    @Test fun fold7RecordedOpenEndsFlat() {
        val m=Motion(0f)
        for (angle in listOf(1,2,23,35,45,50,57,62,69,73,79,85,89,96,105,108,119,129,136,143,148,160,176)) {
            m.track(renderAngle(angle.toFloat()))
            repeat(5) { m.step(1f/120) }
        }
        repeat(50) {m.step(1f/120)}
        assertEquals(180f,m.value,0f)
        assertEquals(0f,FoldLightCurve.strength(m.value),.00001f)
    }
    @Test fun monotonicAndStable() {
        for (i in 0..1799) assertTrue(renderAngle(i/10f)<=renderAngle((i+1)/10f))
        for (i in 12..160) assertEquals(i.toFloat(),renderAngle(i.toFloat()),0f)
        for (i in 170..180) assertEquals(180f,renderAngle(i.toFloat()),0f)
        assertTrue(renderAngle(163f)<170f)
    }
    @Test fun noMissedSmallFinalStep() {
        val g=ScreenMotion()
        g.sample(179.8f,1000)
        assertTrue(g.sample(180f,1020))
        assertFalse(g.sample(180f,1030))
        assertFalse(g.wantsFrame(1030))
    }
    @Test fun newTestIgnoresPreviousTouchBlock() {
        val g=ScreenMotion()
        g.dismiss(900)
        g.reset()
        assertTrue(g.sample(18f,940))
        assertTrue(g.wantsFrame(950))
    }
}
