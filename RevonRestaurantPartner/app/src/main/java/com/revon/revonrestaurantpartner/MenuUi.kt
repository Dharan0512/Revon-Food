package com.revon.revonrestaurantpartner

import android.animation.ObjectAnimator
import android.app.Activity
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.textfield.MaterialAutoCompleteTextView

/** Small helpers shared by the Menu & Inventory screens. */
internal fun Activity.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

/** These screens are dark in every system theme, so the bar icons must always be light. */
internal fun ComponentActivity.enableDarkEdgeToEdge() {
    val style = SystemBarStyle.dark(Color.TRANSPARENT)
    enableEdgeToEdge(style, style)
}

internal fun Activity.applySystemBarPadding() {
    ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content)) { view, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
        )
        view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        insets
    }
}

internal fun Activity.fillSkeleton(container: LinearLayout, rows: Int, heightDp: Int) {
    repeat(rows) {
        container.addView(
            View(this).apply { setBackgroundResource(R.drawable.menu_card_background) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)).apply {
                topMargin = dp(12)
            }
        )
    }
    ObjectAnimator.ofFloat(container, View.ALPHA, 1f, 0.4f).apply {
        duration = 700
        repeatMode = ObjectAnimator.REVERSE
        repeatCount = ObjectAnimator.INFINITE
        // Stops with the view, so no animation outlives the screen.
        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = start()
            override fun onViewDetachedFromWindow(v: View) = cancel()
        })
        if (container.isAttachedToWindow) start()
    }
}

internal fun MaterialAutoCompleteTextView.suggest(values: List<String>) {
    setAdapter(ArrayAdapter(context, android.R.layout.simple_list_item_1, values))
    threshold = 1
}
