package com.bellatrixos.ui

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.bellatrixos.R
import java.util.function.Consumer
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * "Install Linux?" prompt shown when a guest command (Terminal, a Linux app) is started before Linux exists, instead
 * of throwing the person into Settings.
 *
 * It is an iOS-style liquid glass card made of plain views, like the rest of the launcher's windows:
 *  - Android 12+: the window itself blurs what is behind it (real backdrop blur, clipped to the card's rounded shape).
 *  - Android 13+: an AGSL shader paints the glass: a bevelled edge with a specular highlight, chromatic dispersion
 *    on the rim, and a sheen that follows the phone's tilt and the finger.
 *  - Older phones get the same layers drawn with plain canvas gradients.
 * The card springs in, the blur ramps up with it, and the buttons squish under the finger.
 */
class LinuxInstallDialog(
    context: Context,
    private val onInstall: () -> Unit,
    private val onCancel: () -> Unit = {},
) : Dialog(context, android.R.style.Theme_Translucent_NoTitleBar) {
    private val density = context.resources.displayMetrics.density
    private val glass = GlassState()
    private var card: GlassLayout? = null
    private var blurRadiusPx = 0
    private var blurOn = false
    private var closing = false
    private var blurListener: Consumer<Boolean>? = null
    private var sensors: SensorManager? = null
    private var tiltListener: SensorEventListener? = null
    private var ticker: ValueAnimator? = null
    private var windowShape: GradientDrawable? = null

    private fun dp(v: Float) = v * density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val w = window ?: return
        w.setBackgroundDrawable(null)
        w.setLayout(min(context.resources.displayMetrics.widthPixels - dp(48f).toInt(), dp(340f).toInt()), ViewGroup.LayoutParams.WRAP_CONTENT)
        w.setGravity(Gravity.CENTER)
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.setDimAmount(0f)
        setCanceledOnTouchOutside(true)
        setOnCancelListener { onCancel() }

        val panel = buildCard()
        card = panel
        setContentView(panel)

        // The window background decides the shape of the blurred area (see "Window blurs" in the Android docs).
        val shape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(CARD_RADIUS_DP)
        }
        windowShape = shape
        w.setBackgroundDrawable(shape)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            blurRadiusPx = dp(38f).toInt()
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            val attrs = w.attributes
            attrs.blurBehindRadius = dp(10f).toInt()
            attrs.dimAmount = 0.18f
            w.attributes = attrs
            val wm = w.windowManager
            blurOn = wm.isCrossWindowBlurEnabled
            val listener = Consumer<Boolean> { enabled ->
                blurOn = enabled
                applyBlur(if (enabled) blurRadiusPx else 0)
            }
            blurListener = listener
            wm.addCrossWindowBlurEnabledListener(listener)
        } else {
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0.45f)
        }
        applyBlur(0)
    }

    /** The card's own tint is drawn by the shader; the window colour only needs to be readable when blur is off. */
    private fun applyBlur(radius: Int) {
        val w = window ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            w.setBackgroundBlurRadius(if (blurOn) radius else 0)
        }
        windowShape?.setColor(if (blurOn) Color.argb(46, 14, 18, 30) else Color.argb(235, 24, 28, 40))
    }

    private fun buildCard(): GlassLayout {
        val root = GlassLayout(context, glass, dp(CARD_RADIUS_DP), Color.rgb(16, 22, 40), 0.34f)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER_HORIZONTAL
        val pad = dp(24f).toInt()
        root.setPadding(pad, dp(26f).toInt(), pad, pad)
        glass.watch(root)

        val badge = GlassText(context, glass, dp(30f), Color.WHITE, 0.16f).apply {
            text = "›_"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(badge, LinearLayout.LayoutParams(dp(60f).toInt(), dp(60f).toInt()))

        val title = TextView(context).apply {
            text = context.getString(R.string.linux_prompt_title)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(dp(6f), 0f, dp(1f), Color.argb(90, 0, 0, 0))
        }
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16f).toInt() })

        val message = TextView(context).apply {
            text = context.getString(R.string.linux_prompt_message)
            setTextColor(Color.argb(214, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.12f)
            setShadowLayer(dp(5f), 0f, dp(1f), Color.argb(80, 0, 0, 0))
        }
        root.addView(message, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f).toInt() })

        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val notNow = glassButton(context.getString(R.string.linux_prompt_cancel), primary = false) { closeWith(onCancel) }
        val install = glassButton(context.getString(R.string.linux_prompt_install), primary = true) { closeWith(onInstall) }
        val gap = dp(6f).toInt()
        row.addView(notNow, LinearLayout.LayoutParams(0, dp(52f).toInt(), 1f).apply { marginEnd = gap })
        row.addView(install, LinearLayout.LayoutParams(0, dp(52f).toInt(), 1f).apply { marginStart = gap })
        root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(22f).toInt() })
        return root
    }

    private fun glassButton(label: String, primary: Boolean, action: () -> Unit): GlassText {
        val tint = if (primary) Color.rgb(10, 132, 255) else Color.WHITE
        val strength = if (primary) 0.58f else 0.16f
        return GlassText(context, glass, dp(26f), tint, strength).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create("sans-serif-medium", if (primary) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = label
            setShadowLayer(dp(4f), 0f, dp(1f), Color.argb(70, 0, 0, 0))
            glass.watch(this)
            bindPress(this)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                action()
            }
        }
    }

    /** iOS-like press: the button squishes in under the finger and springs back with a little bounce. */
    private fun bindPress(v: View) {
        fun spring(prop: DynamicAnimation.ViewProperty, to: Float, bounce: Float) =
            SpringAnimation(v, prop, to).apply {
                spring.stiffness = SpringForce.STIFFNESS_MEDIUM
                spring.dampingRatio = bounce
            }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    spring(DynamicAnimation.SCALE_X, 0.94f, SpringForce.DAMPING_RATIO_NO_BOUNCY).start()
                    spring(DynamicAnimation.SCALE_Y, 0.94f, SpringForce.DAMPING_RATIO_NO_BOUNCY).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    spring(DynamicAnimation.SCALE_X, 1f, SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY).start()
                    spring(DynamicAnimation.SCALE_Y, 1f, SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY).start()
                }
            }
            false
        }
    }

    private fun closeWith(then: () -> Unit) {
        // Run the choice first so the install starts at once; the card then melts away.
        then()
        dismiss()
    }

    override fun onStart() {
        super.onStart()
        startTilt()
        startTicker()
        animateIn()
    }

    override fun onStop() {
        stopTilt()
        ticker?.cancel()
        ticker = null
        super.onStop()
    }

    override fun dismiss() {
        val c = card
        val w = window
        if (closing || c == null || w == null || !isShowing) {
            finishDismiss()
            return
        }
        closing = true
        c.animate().cancel()
        c.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(170).setInterpolator(DecelerateInterpolator()).withEndAction { finishDismiss() }.start()
        ValueAnimator.ofFloat(1f, 0f).setDuration(170).apply {
            addUpdateListener { applyBlur((blurRadiusPx * it.animatedValue as Float).toInt()) }
            start()
        }
    }

    private fun finishDismiss() {
        val w = window
        val l = blurListener
        if (l != null && w != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { w.windowManager.removeCrossWindowBlurEnabledListener(l) }
        }
        blurListener = null
        if (isShowing) super.dismiss()
    }

    private fun animateIn() {
        val c = card ?: return
        c.alpha = 0f
        c.scaleX = 0.84f
        c.scaleY = 0.84f
        c.animate().alpha(1f).setDuration(160).start()
        SpringAnimation(c, DynamicAnimation.SCALE_X, 1f).apply {
            spring.stiffness = SpringForce.STIFFNESS_LOW
            spring.dampingRatio = 0.62f
            start()
        }
        SpringAnimation(c, DynamicAnimation.SCALE_Y, 1f).apply {
            spring.stiffness = SpringForce.STIFFNESS_LOW
            spring.dampingRatio = 0.62f
            start()
        }
        ValueAnimator.ofFloat(0f, 1f).setDuration(340).apply {
            interpolator = DecelerateInterpolator()
            addUpdateListener { applyBlur((blurRadiusPx * it.animatedValue as Float).toInt()) }
            start()
        }
    }

    /** One clock for every glass surface in the card: eases the light and the finger glow and repaints them. */
    private fun startTicker() {
        ticker?.cancel()
        ticker =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1000
                repeatCount = ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { glass.tick() }
                start()
            }
    }

    private fun startTilt() {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val l =
            object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    // Upright and still the light comes from the top left; leaning the phone swings it.
                    val tx = (-event.values[0] / 9.81f).coerceIn(-1f, 1f)
                    val ty = ((event.values[1] / 9.81f) - 0.75f).coerceIn(-1f, 1f)
                    glass.setTilt(tx, ty)
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
        sensors = sm
        tiltListener = l
        sm.registerListener(l, accel, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopTilt() {
        tiltListener?.let { sensors?.unregisterListener(it) }
        tiltListener = null
    }

    private companion object {
        const val CARD_RADIUS_DP = 34f
    }
}
