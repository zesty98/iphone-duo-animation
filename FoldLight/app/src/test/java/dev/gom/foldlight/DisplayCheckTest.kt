package dev.gom.foldlight

import org.junit.Assert.*
import org.junit.Test

class DisplayCheckTest {
    private fun runTest(vararg events:String):String {
        val check=DisplayCheck()
        check.record("TEST_ARMED")
        check.record("TEST_RUN")
        for (event in events) check.record(event)
        check.record("TEST_DONE")
        return check.summary()
    }
    @Test fun independentNativeWindowDoesNotWaitForGL() {
        assertTrue(runTest("LOCAL_READY","CANVAS_ONLY","ATTACHED","DRAW","CANVAS_FRAME",
            "COMMIT").contains("제출 확인"))
    }
    @Test fun drawingDoesNotProvePresentation() {
        assertTrue(runTest("LOCAL_READY","ATTACHED","DRAW","CANVAS_FRAME","NO_COMMIT")
            .contains("제출 미확인"))
    }
    @Test fun separatesCaptureAndWindowFailures() {
        assertTrue(runTest("LOCAL_ERROR_3").contains("LOCAL_ERROR_3"))
        assertTrue(runTest("LOCAL_READY","OVERLAY_FAILED").contains("창 연결 미확인"))
        assertTrue(runTest("LOCAL_READY","ATTACHED","NO_LAYOUT").contains("그리기 미확인"))
    }
    @Test fun abortedTestCannotBeConfirmedByLaterGesture() {
        assertTrue(runTest("TEST_INTERRUPTED","COMMIT").contains("중단"))
    }
    @Test fun freshCheckForEveryRun() {
        val check=DisplayCheck()
        repeat(50) { n ->
            check.record("TEST_ARMED")
            if(n%2==0) check.record("COMMIT")
            check.record("TEST_DONE")
            assertEquals(n%2==0,check.summary().contains("제출 확인"))
        }
    }
}
