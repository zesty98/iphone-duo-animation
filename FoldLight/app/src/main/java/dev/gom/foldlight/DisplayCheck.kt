package dev.gom.foldlight

/** Service-local test history. A submitted frame cannot prove visibility.
 * No app names, screenshots, view hierarchy or other app events are stored. */
internal class DisplayCheck {
    private var testing=false
    private var received=false
    private var attached=false
    private var drew=false
    private var submitted=false
    private var failure=""
    private var text="표시 점검 · 실행 전"
    fun summary()=text
    fun record(event:String) {
        if (event=="TEST_ARMED" || event=="TEST_RESUMED") {
            testing=true
            received=false
            attached=false
            drew=false
            submitted=false
            failure=""
            text="표시 점검 · 시작 대기"
        }
        if (!testing) return
        when(event) {
            "TEST_RUN" -> text="표시 점검 · 진행 중"
            "LOCAL_READY" -> received=true
            "ATTACHED" -> attached=true
            "CANVAS_FRAME","DRAW" -> drew=true
            "CAPTURE_FRAME","COMMIT" -> submitted=true
            "LIVE_BLUR","LIVE_SHADE","EMPTY","OVERLAY_FAILED","CAPTURE_ERROR",
            "NO_CANVAS_DRAW","PANEL_SIZE","PANEL_MISMATCH","SHOT_TIMEOUT","NO_LAYOUT" -> failure=event
            "TEST_INTERRUPTED","STOP","TAP_DISMISS" -> {
                text="표시 점검 · 중단 ($event)"
                testing=false
            }
            "TEST_DONE" -> {
                val state=when {
                    submitted -> "프레임 제출 확인"
                    drew -> "그리기 호출 · 제출 미확인"
                    attached -> "창 연결 · 그리기 미확인"
                    received -> "캡처 완료 · 창 연결 미확인"
                    else -> "캡처와 창 연결 미확인"
                }
                text="표시 점검 · "+state+if (failure.isEmpty()) "" else " ($failure)"
                testing=false
            }
            else -> if (event.startsWith("LOCAL_ERROR_")) failure=event
        }
    }
}
