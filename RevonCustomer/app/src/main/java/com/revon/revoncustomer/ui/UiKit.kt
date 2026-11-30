package com.revon.revoncustomer.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.revon.revoncustomer.R
import com.revon.revoncustomer.data.Dish
import com.revon.revoncustomer.data.FoodType
import com.revon.revoncustomer.data.Money

/** Shared building blocks of the Revon design system. */

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
internal fun Context.color(id: Int): Int = ContextCompat.getColor(this, id)
internal fun View.show(visible: Boolean) { visibility = if (visible) View.VISIBLE else View.GONE }

internal val animationsOn: Boolean
    get() = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()

/** The app is light in every system theme, so the bar icons are always dark. */
internal fun ComponentActivity.revonEdgeToEdge() {
    val style = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
    enableEdgeToEdge(style, style)
}

/** Pads [top] below the status bar and [bottom] above the navigation bar or keyboard. */
internal fun Activity.applyInsets(top: View?, bottom: View?) {
    val root = findViewById<View>(android.R.id.content)
    val topPad = top?.paddingTop ?: 0
    val bottomPad = bottom?.paddingBottom ?: 0
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        view.updatePadding(left = bars.left, right = bars.right)
        top?.updatePadding(top = topPad + bars.top)
        bottom?.updatePadding(bottom = bottomPad + maxOf(bars.bottom, ime.bottom))
        insets
    }
}

private class SizedDrawable(drawable: android.graphics.drawable.Drawable, private val size: Int) :
    androidx.appcompat.graphics.drawable.DrawableWrapperCompat(drawable) {
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
}

/** Long lines are hard to read on tablets: centre the content in a comfortable column. */
internal fun View.comfortableWidth(maxDp: Int = 680) {
    val extra = (context.resources.configuration.screenWidthDp - maxDp) / 2
    if (extra > 0) updatePadding(left = paddingLeft + context.dp(extra), right = paddingRight + context.dp(extra))
}

internal fun ImageView.photo(url: String, fallback: Int = R.drawable.art_dish) {
    Glide.with(this).clear(this)
    val height = layoutParams?.height?.takeIf { it > 0 } ?: context.dp(120)
    val art = ContextCompat.getDrawable(context, fallback)?.let { SizedDrawable(it, (height * 0.56f).toInt()) }
    if (url.isBlank()) {
        scaleType = ImageView.ScaleType.CENTER
        setImageDrawable(art)
        return
    }
    scaleType = ImageView.ScaleType.CENTER_CROP
    Glide.with(this).load(url).centerCrop()
        .transition(DrawableTransitionOptions.withCrossFade(180))
        .listener(object : com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable> {
            override fun onLoadFailed(
                e: com.bumptech.glide.load.engine.GlideException?, model: Any?,
                target: com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable>, isFirstResource: Boolean
            ): Boolean {
                // A broken photo looks like a dish without one, not like an error.
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(art)
                return true
            }

            override fun onResourceReady(
                resource: android.graphics.drawable.Drawable, model: Any,
                target: com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable>?,
                dataSource: com.bumptech.glide.load.DataSource, isFirstResource: Boolean
            ) = false
        }).into(this)
}

internal fun Dish.priceText(context: Context, struckColor: Int = R.color.revon_muted): CharSequence {
    if (discountPercent == null) return Money.rupees(price)
    val text = SpannableStringBuilder(Money.rupees(price)).append("  ")
    val start = text.length
    text.append(Money.rupees(listPrice))
    text.setSpan(StrikethroughSpan(), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    text.setSpan(ForegroundColorSpan(context.color(struckColor)), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    return text
}

internal fun Context.textView(value: CharSequence, style: Int, colorId: Int? = null): TextView = TextView(this).apply {
    TextViewCompat.setTextAppearance(this, style)
    text = value
    colorId?.let { setTextColor(color(it)) }
}

internal fun View.snack(message: String, action: String? = null, onAction: () -> Unit = {}): Snackbar =
    Snackbar.make(this, message, if (action == null) Snackbar.LENGTH_LONG else 6000).apply {
        setTextMaxLines(4)
        view.background = GradientDrawable().apply {
            setColor(context.color(R.color.revon_ink))
            cornerRadius = context.dp(14).toFloat()
        }
        setTextColor(Color.WHITE)
        setActionTextColor(context.color(R.color.revon_yellow))
        if (action != null) setAction(action) { onAction() }
        show()
    }

/** Firestore's own messages are for developers; customers get a plain sentence. */
internal fun Exception.friendly(): String =
    if ((this as? com.google.firebase.firestore.FirebaseFirestoreException)?.code ==
        com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE) "You seem to be offline. Please try again."
    else if (this is com.google.firebase.firestore.FirebaseFirestoreException) "Something went wrong. Please try again."
    else localizedMessage ?: "Something went wrong. Please try again."

internal fun View.pulse() {
    if (!animationsOn) return
    animate().cancel()
    scaleX = 0.86f
    scaleY = 0.86f
    animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2.4f)).start()
}

internal fun heading(view: View) = ViewCompat.setAccessibilityHeading(view, true)

/** Square-and-dot mark used in India for veg, non-veg and egg. */
class FoodMarkView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var type: FoodType = FoodType.VEG
        set(value) {
            field = value
            contentDescription = value.label
            invalidate()
        }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val stroke = context.dp(1) * 1.4f
        paint.color = context.color(
            when (type) {
                FoodType.VEG -> R.color.revon_success
                FoodType.NON_VEG -> R.color.revon_error
                FoodType.EGG -> R.color.revon_egg
            }
        )
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        val r = context.dp(3).toFloat()
        canvas.drawRoundRect(stroke, stroke, width - stroke, height - stroke, r, r, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(width / 2f, height / 2f, width * 0.23f, paint)
    }
}

/** "Add" that turns into − n +. Reports wanted quantities; the owner decides and calls [bind]. */
class StepperView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    private val add = context.textView("Add", R.style.Text_Revon_Label).apply {
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.bg_add)
        isClickable = true
        isFocusable = true
    }
    private val row = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.bg_stepper)
    }
    private val minus = symbol(R.drawable.ic_minus)
    private val plus = symbol(R.drawable.ic_plus)
    private val count = context.textView("0", R.style.Text_Revon_Label).apply { gravity = Gravity.CENTER }
    private var quantity = 0

    /** Full-width primary look for the dish sheet. */
    var prominent = false
        set(value) {
            field = value
            add.text = if (value) "Add to cart" else "Add"
            add.setBackgroundResource(if (value) R.drawable.bg_stepper else R.drawable.bg_add)
        }
    var onChange: (Int) -> Unit = {}

    init {
        minimumHeight = context.dp(40)
        addView(add, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(minus, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        row.addView(count, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { weight = 0.6f })
        row.addView(plus, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        add.setOnClickListener { onChange(1) }
        minus.setOnClickListener { onChange(quantity - 1) }
        plus.setOnClickListener { onChange(quantity + 1) }
    }

    private fun symbol(icon: Int) = ImageView(context).apply {
        setImageResource(icon)
        val pad = context.dp(9)
        setPadding(pad, pad, pad, pad)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setBackgroundResource(R.drawable.bg_row_ripple)
        isClickable = true
        isFocusable = true
    }

    fun bind(name: String, value: Int, max: Int) {
        if (value != quantity && value > 0 && isAttachedToWindow) count.pulse()
        quantity = value
        add.show(value == 0)
        row.show(value > 0)
        count.text = value.toString()
        count.contentDescription = "$value of $name in cart"
        plus.alpha = if (value >= max) 0.35f else 1f
        add.contentDescription = "Add $name to cart"
        plus.contentDescription = "Add one more $name"
        minus.contentDescription = if (value == 1) "Remove $name" else "Remove one $name"
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = StepperView::class.java.name
    }
}

/** Loading placeholder that breathes gently, or stays still when animations are off. */
class SkeletonView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private var animator: ObjectAnimator? = null

    init { setBackgroundResource(R.drawable.bg_soft) }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animationsOn) return
        animator = ObjectAnimator.ofFloat(this, ALPHA, 1f, 0.45f).apply {
            duration = 750
            repeatMode = ObjectAnimator.REVERSE
            repeatCount = ObjectAnimator.INFINITE
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}

/**
 * Holds empty, error and loading states on top of a list. When it has nothing to show it
 * must let touches through, or the list below cannot be tapped.
 */
class OverlayScrollView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    androidx.core.widget.NestedScrollView(context, attrs) {
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        val content = getChildAt(0)
        if (content == null || content.visibility != VISIBLE || content.height == 0) return false
        return super.dispatchTouchEvent(event)
    }
}

/** Illustration, title, sentence and optional action: for empty, error and offline states. */
class StateView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val pad = context.dp(28)
        setPadding(pad, context.dp(36), pad, context.dp(36))
    }

    fun set(art: Int, title: String, text: String, action: String? = null, onAction: () -> Unit = {}) {
        removeAllViews()
        addView(ImageView(context).apply { setImageResource(art) }, LayoutParams(context.dp(112), context.dp(112)))
        addView(context.textView(title, R.style.Text_Revon_Heading).apply { gravity = Gravity.CENTER; heading(this) },
            params(16))
        addView(context.textView(text, R.style.Text_Revon_Body, R.color.revon_muted_strong).apply { gravity = Gravity.CENTER },
            params(6))
        if (action != null) {
            addView(revonButton(context, action) { onAction() },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(20) })
        }
    }

    private fun params(top: Int) = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        .apply { topMargin = context.dp(top) }
}

internal enum class ButtonKind(val layout: Int) {
    PRIMARY(R.layout.button_primary), OUTLINE(R.layout.button_outline), TEXT(R.layout.button_text)
}

internal fun revonButton(
    context: Context, label: String, kind: ButtonKind = ButtonKind.PRIMARY, onClick: (MaterialButton) -> Unit
): MaterialButton = (LayoutInflater.from(context).inflate(kind.layout, null) as MaterialButton).apply {
    text = label
    setOnClickListener { onClick(this) }
}

/** Bottom sheet used for location, filters, dish details and choices. */
class RevonSheet(private val context: Context, title: String, message: String? = null, cancelable: Boolean = true) {
    val dialog = BottomSheetDialog(context)
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(20))
    }

    init {
        dialog.setCancelable(cancelable)
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.maxWidth = context.dp(640)
        dialog.behavior.isDraggable = cancelable
        content.addView(View(context).apply { setBackgroundResource(R.drawable.bg_handle) },
            LinearLayout.LayoutParams(context.dp(40), context.dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = context.dp(16) })
        if (title.isNotEmpty()) content.addView(context.textView(title, R.style.Text_Revon_Title).apply { heading(this) })
        if (message != null) add(context.textView(message, R.style.Text_Revon_Body, R.color.revon_muted_strong), 8)
        dialog.setContentView(androidx.core.widget.NestedScrollView(context).apply { addView(content) })
    }

    fun add(view: View, topDp: Int = 0, heightPx: Int = ViewGroup.LayoutParams.WRAP_CONTENT): RevonSheet {
        content.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx)
            .apply { topMargin = context.dp(topDp) })
        return this
    }

    fun row(icon: Int, title: String, subtitle: String? = null, trailing: View? = null, onClick: () -> Unit): RevonSheet {
        add(sheetRow(context, icon, title, subtitle, trailing) {
            dialog.dismiss()
            onClick()
        }, 4)
        return this
    }

    /** [onClick] returns true when the sheet should close. */
    fun button(label: String, kind: String = "primary", onClick: (MaterialButton) -> Boolean): RevonSheet {
        val style = when (kind) {
            "outline" -> ButtonKind.OUTLINE
            "text" -> ButtonKind.TEXT
            else -> ButtonKind.PRIMARY
        }
        add(revonButton(context, label, style) { if (onClick(it)) dialog.dismiss() }, if (kind == "text") 4 else 12)
        return this
    }

    fun show(): RevonSheet {
        dialog.show()
        return this
    }
}

internal fun sheetRow(
    context: Context, icon: Int, title: String, subtitle: String?, trailing: View? = null, onClick: () -> Unit
): View = LinearLayout(context).apply {
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = context.dp(60)
    setBackgroundResource(R.drawable.bg_card)
    isClickable = true
    isFocusable = true
    setOnClickListener { onClick() }
    setPadding(0, context.dp(6), 0, context.dp(6))
    addView(ImageView(context).apply {
        setImageResource(icon)
        val pad = context.dp(11)
        setPadding(pad, pad, pad, pad)
        setBackgroundResource(R.drawable.bg_circle_soft)
    }, LinearLayout.LayoutParams(context.dp(44), context.dp(44)))
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(context.textView(title, R.style.Text_Revon_Subtitle))
        if (!subtitle.isNullOrBlank()) addView(context.textView(subtitle, R.style.Text_Revon_Caption).apply { maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END })
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(14) })
    if (trailing != null) addView(trailing)
    else addView(ImageView(context).apply {
        setImageResource(R.drawable.ic_chevron_right)
        imageTintList = ColorStateList.valueOf(context.color(R.color.revon_disabled))
    }, LinearLayout.LayoutParams(context.dp(20), context.dp(20)))
}
