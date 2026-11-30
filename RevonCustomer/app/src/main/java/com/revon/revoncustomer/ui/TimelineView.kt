package com.revon.revoncustomer.ui

import android.animation.ObjectAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.revon.revoncustomer.R
import com.revon.revoncustomer.data.OrderStatus

/** The seven order steps. The current one breathes; a new step pops in. */
internal class TimelineView(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private var shown: OrderStatus? = null
    private var breathing: ObjectAnimator? = null

    init { orientation = VERTICAL }

    fun bind(status: OrderStatus) {
        if (status == shown) return
        val advanced = shown != null
        shown = status
        breathing?.cancel()
        removeAllViews()
        OrderStatus.timeline.forEach { step ->
            val done = step.step < status.step || status == OrderStatus.DELIVERED
            val current = step.step == status.step && status != OrderStatus.DELIVERED
            val dot = ImageView(context).apply {
                val pad = context.dp(6)
                setPadding(pad, pad, pad, pad)
                setBackgroundResource(if (done || current) R.drawable.bg_circle_yellow else R.drawable.bg_circle_soft)
                if (done) setImageResource(R.drawable.ic_check)
                else if (current) setImageResource(R.drawable.bg_badge_ink)
                if (current) imageTintList = ColorStateList.valueOf(context.color(R.color.revon_ink))
            }
            val rail = FrameLayout(context).apply {
                if (step != OrderStatus.timeline.last()) addView(View(context).apply {
                    setBackgroundColor(context.color(if (done) R.color.revon_yellow else R.color.revon_border))
                }, FrameLayout.LayoutParams(context.dp(3), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL).apply { topMargin = context.dp(28) })
                addView(dot, FrameLayout.LayoutParams(context.dp(28), context.dp(28), Gravity.CENTER_HORIZONTAL or Gravity.TOP))
            }
            val text = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(context.textView(step.title, if (current) R.style.Text_Revon_Subtitle else R.style.Text_Revon_Body,
                    if (done || current) R.color.revon_ink else R.color.revon_muted_strong))
                if (current) addView(context.textView(step.message, R.style.Text_Revon_Caption))
                setPadding(context.dp(14), context.dp(2), 0, context.dp(18))
            }
            addView(LinearLayout(context).apply {
                addView(rail, LayoutParams(context.dp(28), ViewGroup.LayoutParams.MATCH_PARENT))
                addView(text, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                contentDescription = step.title + when { done -> ", done"; current -> ", in progress"; else -> ", not yet" }
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            if (current) {
                if (advanced) dot.pulse()
                if (animationsOn) breathing = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.55f).apply {
                    duration = 900
                    repeatMode = ObjectAnimator.REVERSE
                    repeatCount = ObjectAnimator.INFINITE
                    start()
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        breathing?.cancel()
        super.onDetachedFromWindow()
    }
}
