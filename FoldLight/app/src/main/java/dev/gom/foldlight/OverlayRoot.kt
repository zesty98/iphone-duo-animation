package dev.gom.foldlight

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.FrameLayout
import android.widget.TextView

/** Both paths use a regular window root and the same diagnostic marker.
 * A frame commit is a render signal, never a claim of user-visible content. */
internal class OverlayRoot(context: Context, effect: View, private val report:(String)->Unit):FrameLayout(context) {
    private val density=resources.displayMetrics.density
    private val badge=TextView(context).apply {
        text="FoldLight  ·  표시 테스트"
        textSize=16f
        setTextColor(Color.WHITE)
        typeface=Typeface.DEFAULT_BOLD
        background=GradientDrawable().apply {
            cornerRadius=26f*density
            setColor(0xff103650.toInt())
            setStroke((2*density).toInt(),0xff6ce3da.toInt())
        }
        val edge=(14*density).toInt()
        setPadding(edge*2,edge,edge*2,edge)
        visibility=GONE
    }
    private var cycle=0
    private var drawn=false
    private var committed=false
    private val checkDraw=Runnable {
        if (!drawn) report("NO_DRAW")
        else if (!committed && isHardwareAccelerated) report("NO_COMMIT")
    }
    init {
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(effect,LayoutParams(-1,-1))
        addView(badge,LayoutParams(-2,-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin=(86*density).toInt()
        })
    }
    private var showAngle=false
    private var isTest=false
    private var label=-1
    fun showBadge(test:Boolean) {
        isTest=test
        showAngle=context.getSharedPreferences("screen",Context.MODE_PRIVATE).getBoolean("showAngle",false)
        label=-1
        badge.text=if (test) "FoldLight  ·  표시 테스트" else ""
        badge.visibility=if(test) VISIBLE else GONE
    }
    fun showAngle(degrees:Float,strength:Float) {
        if (!showAngle) return
        val n=(degrees+.5f).toInt()
        val percent=FoldLightCurve.percent(strength)
        val measured=if(isTest) null else PhoneHinge.halDegrees?.toInt()
        val key=n*101+percent+((measured ?: -1)+1)*20000
        if (key==label) return
        label=key
        badge.text=(if (isTest) "테스트 " else if(measured!=null) "실측 $measured° · 표시 " else "표시 ")+"$n°   ·   강도 $percent%"
        badge.visibility=VISIBLE
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        drawn=false
        committed=false
        cycle++
        report("ATTACHED")
        postDelayed(checkDraw,650)
    }
    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        if (!drawn && width>0 && height>0) {
            drawn=true
            report("DRAW")
            val serial=cycle
            if (isHardwareAccelerated) viewTreeObserver.registerFrameCommitCallback {
                post {
                    if (serial==cycle && isAttachedToWindow) {
                        committed=true
                        report("COMMIT")
                    }
                }
            }
        }
        super.dispatchDraw(canvas)
    }
    override fun onDetachedFromWindow() {
        cycle++
        removeCallbacks(checkDraw)
        super.onDetachedFromWindow()
    }
}
