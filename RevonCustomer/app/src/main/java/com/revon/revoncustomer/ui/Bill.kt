package com.revon.revoncustomer.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.revon.revoncustomer.R

/** A transparent price breakdown. Only lines that are really charged are added. */
internal fun LinearLayout.billLine(label: String, value: String, strong: Boolean = false, colorId: Int? = null) {
    val style = if (strong) R.style.Text_Revon_Subtitle else R.style.Text_Revon_Body
    addView(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, context.dp(5), 0, context.dp(5))
        addView(context.textView(label, style, colorId), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(context.textView(value, style, colorId).apply { gravity = Gravity.END })
    })
}

internal fun LinearLayout.billDivider() = addView(View(context).apply { setBackgroundColor(0xFFE2E2DE.toInt()) },
    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(1)).apply {
        topMargin = context.dp(8)
        bottomMargin = context.dp(8)
    })
