package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class HalAnglesTest {
    private val ns=1022768775216892L
    private fun sample(deg:Int,offset:Long=0)=HalAngle(ns+offset,1,deg.toFloat())

    @Test fun samsungFormat() {
        val line="handle_sns_client_event:107, [0]folding_angle ts=$ns ns value [  2/0] ([0/0/1/1])"
        assertEquals(sample(2),HalParser.parse(line))
        assertEquals(HalAngle(ns,2,23f),HalParser.parse("[0]lid_angle_fusion  ts=$ns ns value [1/\u00a023/3] [ 23/3]"))
        assertEquals(HalAngle(ns,2,176f),HalParser.parse("lid_angle_fusion ts=$ns ns value [3/176/3] [176/3]"))
    }
    @Test fun rejectUnrelatedOrMalformed() {
        for (line in listOf("hinge_angle ts=$ns ns value 90/ 47/0","lid_angle_fusion submit_sensors_hal_event 1/23/3",
            "folding_angle ts=$ns ns value [181/0]","folding_angle ts=$ns ns value [-1/3]",
            "lid_angle_fusion ts=$ns ns value [2/-1/3]","folding_angle ts=$ns ns value [NaN/0]",
            "folding_angle ts=9999999999999999999 ns value [106/0]","lid_angle_fusion ts=$ns ns value [0]"))
            assertNull(line,HalParser.parse(line))
    }
    @Test fun newSessionRejectsTailAndLatePackets() {
        val w=HalWindow(ns)
        assertFalse(w.accept(sample(20,-1),ns))
        assertFalse(w.accept(sample(90),ns+900000000))
        assertFalse(w.accept(sample(90,300000000),ns))
        assertTrue(w.accept(sample(90,5000000),ns+5100000))
        assertFalse(w.accept(sample(20,4900000),ns+5100000))
        assertFalse(w.accept(HalAngle(ns+9000000,2,Float.NaN),ns+9100000))
    }
    @Test fun releaseAlwaysWinsOverDuplicate() {
        val w=HalWindow(ns)
        assertTrue(w.accept(sample(160),ns))
        assertFalse(w.accept(HalAngle(ns+1000,2,160f),ns+2000))
        assertTrue(w.accept(HalAngle(ns+2500,2,172f),ns+3000))
        assertEquals(172f,w.last!!.degrees,0f)
    }
    @Test fun replayFold7Intervals() {
        val offsets=listOf(0,35,195,275,4595,4635,4715,4795,6395,6555,7435,7475,7515,7875,8715,8755,8915,9795,9835,9875,10755,10795,11795)
        val angles=listOf(1,2,23,35,45,50,57,62,69,73,79,85,89,96,105,108,119,129,136,143,148,160,176)
        val gate=ScreenMotion()
        val w=HalWindow(ns)
        gate.sample(0f,0,true)
        for ((dt,a) in offsets.zip(angles)) {
            val v=sample(a,dt*1000000L)
            assertTrue(w.accept(v,v.ns+3000000))
            gate.sample(v.degrees,dt.toLong())
            repeat(90) { gate.motion.step(1f/60) }
            if(a==35) assertEquals(35f,gate.heldAngle(4550L)!!,0f)
            assertEquals(if(a>=170) 180f else a.toFloat(),gate.motion.value,.001f)
        }
        assertFalse(gate.wantsFrame(12000L))
    }
    @Test fun noDriftDuringHold() {
        val p=AnglePriority()
        p.direct(sample(35))
        assertFalse(p.allowLocal(Pose(90f),ns+140000000))
        assertFalse(p.allowLocal(Pose(48f,true),ns+4200000000L))
        assertEquals(sample(35),p.measured)
        p.clear()
        assertTrue(p.allowLocal(Pose(48f,true),ns+4300000000L))
    }
    @Test fun coarseEndWaitsForMeasurement() {
        val p=AnglePriority()
        p.direct(sample(160))
        assertFalse(p.allowLocal(Pose(180f),ns+200000000))
        assertEquals(180f,p.pending!!,0f)
        p.direct(sample(164,230000000))
        assertNull(p.pending)
        assertTrue(p.allowLocal(Pose(180f),ns+800000000))
        assertNull(p.measured)
    }
    @Test fun labelsSeparateSources() {
        val stats=GestureStats()
        stats.record(Pose(47f,true))
        assertEquals("SHIZUKU_SAMPLE",stats.record(Pose(50f,hal=true)))
        stats.record(Pose(55f,hal=true))
        assertTrue(stats.summary().contains("Shizuku 2회"))
        assertTrue(stats.summary().contains("자이로 추정 1회"))
    }
    @Test fun perspectiveAndBlurUseSamePose() {
        val entry=Frame(1845,2048,90f,1,0,entry=0f)
        assertEquals(0f,entry.tilt,0f)
        assertEquals(-45f,entry.copy(entry=1f).tilt,0f)
        assertEquals(-60f,entry.copy(angle=60f,entry=1f).tilt,0f)
        assertEquals(-75f,entry.copy(entry=1f,viewModel=2).tilt,0f)
        assertEquals(0f,entry.copy(entry=1f,viewModel=1).tilt,0f)
        assertEquals(0f,entry.copy(entry=1f,mode=0).tilt,0f)
        assertEquals(.36f,entry.copy(entry=1f,viewModel=1).strength,0f)
    }
}
