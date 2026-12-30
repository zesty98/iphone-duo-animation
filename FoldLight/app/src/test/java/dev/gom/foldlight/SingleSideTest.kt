package dev.gom.foldlight
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class SingleSideTest {
    private val h=HingeEstimate(singleSide=true)
    private var time=1_000_000_000L
    private val gate=ScreenMotion()
    private var angle=180f
    private fun send(p:Pose?) {
        if(p==null) return
        angle=p.degrees
        gate.sample(angle,time/1000000)
    }
    private fun hinge(v:Float) { send(h.hinge(v,++time)) }
    private fun turn(d:Float,ms:Int=20,tilt:Float=0f) {
        time+=ms*1_000_000L
        val y=d*17.4532925f/ms
        send(h.gyro(time,tilt*y,y,0f))
    }
    private fun closeTo90() {
        hinge(180f)
        repeat(30) {turn(-1f)}
        hinge(90f)
        repeat(60){turn(-1f)}
        assertEquals(90f,angle,1f)
    }
    @Test fun fixedRightClosingHoldingReversingAndReleasing() {
        repeat(30) {
            closeTo90()
            for (a in listOf(75,60,45,30)) {
                repeat(15) {turn(-1f)}
                repeat(45) {gate.motion.step(.016f)}
                assertEquals(a.toFloat(),gate.motion.value,1f)
                val held=angle
                repeat(150) {turn(0f)}
                assertEquals(held,angle,0f)
            }
            repeat(90) {turn(1f)}
            assertEquals(120f,angle,1f)
            hinge(180f)
            assertFalse(gate.wantsFrame(time/1000000))
        }
    }
    @Test fun oneSidedOpeningDoesNotClipAtRightAngle() {
        hinge(0f); repeat(20){turn(1f)}; hinge(90f)
        repeat(43){turn(1f)}
        assertEquals(90f,angle,1f)
        repeat(45){turn(1f)}
        assertEquals(135f,angle,1f)
    }
    @Test fun delayedSignalDoesNotBeginCloseAt90() {
        hinge(180f); repeat(20){turn(0f)}; hinge(90f)
        assertEquals(150f,angle,0f)
        repeat(100){turn(-1f)}
        assertEquals(50f,angle,1f)
    }
    @Test fun sparseAndTiltedSamples() {
        closeTo90()
        repeat(15){turn(-3f,100,1.3f)}
        assertEquals(45f,angle,1f)
        turn(-3f,500)
        assertEquals(45f,angle,1f)
    }
    @Test fun verySlowClosingAndQuietHold() {
        closeTo90()
        repeat(1000){turn(-.02f)}
        assertEquals(70f,angle,1f)
        val held=angle
        repeat(2000) {turn(.005f)}
        assertEquals(held,angle,0f)
    }
    @Test fun separateHistoryForClosingOpeningAndLateFrames() {
        val history=GestureHistory()
        history.record(Pose(180f),true)
        history.record(Pose(150f,true))
        history.record(Pose(38f,true))
        val closing=history.meter!!
        closing.submit(99f)
        history.record(Pose(0f))
        history.record(Pose(47f,true))
        history.meter!!.submit(100f)
        closing.submit(38f)
        history.record(Pose(180f))
        val summary=history.summary()
        assertTrue(summary.contains("접기 시작 · 중간 각도 38° ~ 150°"))
        assertTrue(summary.contains("펼치기 시작 · 중간 각도 47°"))
        assertTrue(summary.contains("90° 미만 1/2"))
        assertTrue(summary.contains("90° 미만 0/1"))
    }
    @Test fun panelSwitchKeepsAcuteInput() {
        val m=Motion(180f)
        handoff(m,false,39f)
        assertEquals(39f,m.value,0f)
    }
}
