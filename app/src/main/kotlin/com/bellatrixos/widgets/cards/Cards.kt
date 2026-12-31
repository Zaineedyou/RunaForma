package com.bellatrixos.widgets.cards

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.view.animation.PathInterpolator
import android.widget.AdapterView
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.bellatrixos.R
import com.bellatrixos.theme.AccentTheme
import com.bellatrixos.theme.CustomAccent
import com.bellatrixos.widgets.UISpinnerAdapter

/** Kartu pengaturan dasar. Layout asli masih dipakai supaya tampilan tidak berubah. */

open class UISettingsCard @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a) {
    @JvmField val u: ImageView
    @JvmField val v: RelativeLayout
    @JvmField val w: TextView
    @JvmField val x: TextView

    init {
        (c.getSystemService("layout_inflater") as LayoutInflater).inflate(R.layout.widget_card, this, true)
        v = findViewById(R.id.btn_ui_card)
        u = findViewById(R.id.img_ui_card)
        val iconEnd = findViewById<ImageView>(R.id.icon_end_ui_card)
        w = findViewById(R.id.title_ui_card)
        x = findViewById(R.id.subtitle_ui_card)
        val array = c.obtainStyledAttributes(a, R.styleable.f4630d)
        try {
            val icon = array.getResourceId(2, 0)
            val iconEndRes = array.getResourceId(1, 0)
            val type = array.getInt(0, 0)
            val title = array.getText(4)
            val subtitle = array.getText(3)
            if (type == 1) {
                v.setBackgroundResource(R.drawable.ui_settings_card_header)
            } else if (type == 2) {
                v.setBackgroundResource(R.drawable.ui_settings_card_footer)
            } else if (type == 3) {
                iconEnd.setImageResource(R.drawable.ic_open_20_regular)
            }
            if (icon != 0) u.setImageResource(icon)
            if (iconEndRes != 0) iconEnd.setImageResource(iconEndRes)
            if (title != null) w.text = title
            if (subtitle != null) {
                x.text = subtitle
            } else {
                a()
            }
        } finally {
            array.recycle()
        }
        AccentTheme.applyCard(findViewById<View>(R.id.btn_ui_card))
    }

    /** Sembunyikan subtitle dan pusatkan judul. */
    fun a() {
        if (x.visibility != View.GONE) {
            x.visibility = View.GONE
            val lp = w.layoutParams as RelativeLayout.LayoutParams
            if (lp.rules[RelativeLayout.CENTER_VERTICAL] == 0) {
                @Suppress("DEPRECATION")
                lp.addRule(RelativeLayout.CENTER_VERTICAL)
                w.layoutParams = lp
            }
        }
    }

    /** More air between the title and the subtitle under it, and between the subtitle's own lines. */
    fun spreadText() {
        x.setPadding(x.paddingLeft, (3 * resources.displayMetrics.density).toInt(), x.paddingRight, x.paddingBottom)
        x.setLineSpacing(0.0f, 1.15f)
    }

    override fun setEnabled(z: Boolean) {
        super.setEnabled(z)
        v.isEnabled = z
        v.alpha = if (z) 1.0f else 0.6f
    }

    fun setImage(i2: Int) {
        u.setImageResource(i2)
    }

    fun setOnCardClickListener(listener: View.OnClickListener?) {
        v.setOnClickListener(listener)
    }

    fun setSubtitle(text: CharSequence?) {
        if (text == null) {
            a()
        } else {
            x.visibility = View.VISIBLE
            x.text = text
        }
    }

    fun setTitle(text: CharSequence?) {
        w.text = text
    }
}

/** Kartu pengaturan yang bisa dibuka-tutup. */
class UISettingsCardCollapse @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a) {
    @JvmField val A: PathInterpolator = PathInterpolator(0.2f, 0.0f, 0.0f, 1.0f)
    @JvmField val u: RelativeLayout
    @JvmField val v: LinearLayout
    @JvmField val w: ImageView
    @JvmField var x: Boolean = false
    @JvmField var y: Boolean = false
    @JvmField var z: View.OnClickListener? = null

    private var fieldsReady = false

    init {
        LayoutInflater.from(c).inflate(R.layout.widget_card_collapse, this, true)
        u = findViewById(R.id.btn_ui_card)
        v = findViewById(R.id.container_expand)
        w = findViewById(R.id.icon_end_ui_card)
        val icon = findViewById<ImageView>(R.id.img_ui_card)
        val title = findViewById<TextView>(R.id.title_ui_card)
        val subtitle = findViewById<TextView>(R.id.subtitle_ui_card)
        val array = c.obtainStyledAttributes(a, R.styleable.f4631e)
        try {
            val iconRes = array.getResourceId(2, 0)
            val label = array.getText(4)
            val sub = array.getText(3)
            if (iconRes != 0) icon.setImageResource(iconRes)
            if (label != null) title.text = label
            if (sub != null) subtitle.text = sub else subtitle.visibility = View.GONE
        } finally {
            array.recycle()
        }
        AccentTheme.applyCard(u)
        v.visibility = View.GONE
        w.rotation = 0.0f
        fieldsReady = true

        u.setOnClickListener { view ->
            if (!y) {
                if (x) {
                    y = true
                    val measuredHeight = v.measuredHeight
                    v.animate().alpha(0.0f).translationY(-22.0f).setDuration(140L)
                        .setInterpolator(A).withEndAction {
                            val animator = ValueAnimator.ofInt(measuredHeight, 0)
                            animator.duration = 260L
                            animator.interpolator = A
                            animator.addUpdateListener(b(this@UISettingsCardCollapse, 1))
                            animator.addListener(object : AnimatorListenerAdapter() {
                                override fun onAnimationEnd(animation: Animator) {
                                    v.visibility = View.GONE
                                    v.alpha = 1.0f
                                    v.translationY = 0.0f
                                    y = false
                                }
                            })
                            animator.start()
                            w.animate().rotation(0.0f).setDuration(260L).setInterpolator(A).start()
                        }.start()
                    u.setBackgroundResource(R.drawable.ui_settings_card_clickable)
                } else {
                    y = true
                    u.setBackgroundResource(R.drawable.ui_settings_card_header_clickable)
                    v.visibility = View.VISIBLE
                    v.measure(
                        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        0
                    )
                    val measuredHeight = v.measuredHeight
                    val lp = v.layoutParams
                    lp.height = 0
                    v.layoutParams = lp
                    v.alpha = 0.0f
                    v.translationY = -22.0f
                    val animator = ValueAnimator.ofInt(0, measuredHeight)
                    animator.duration = 260L
                    animator.interpolator = A
                    animator.addUpdateListener(b(this@UISettingsCardCollapse, 0))
                    animator.addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            val lp2 = v.layoutParams
                            lp2.height = ViewGroup.LayoutParams.WRAP_CONTENT
                            v.layoutParams = lp2
                            y = false
                            w.animate().rotation(180.0f).setDuration(260L)
                                .setInterpolator(this@UISettingsCardCollapse.A).start()
                        }

                        override fun onAnimationStart(animation: Animator) {
                            v.animate().alpha(1.0f).translationY(0.0f).setStartDelay(160L)
                                .setDuration(220L).setInterpolator(this@UISettingsCardCollapse.A).start()
                        }
                    })
                    animator.start()
                }
                x = !x
            }
            z?.onClick(view)
        }
    }

    companion object {
        const val B: Int = 0
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        if (!fieldsReady) return
        var child: View? = null
        var index = childCount - 1
        while (index >= 0) {
            val candidate = getChildAt(index)
            if (candidate.id != R.id.root_widget_card) {
                removeViewAt(index)
                child = candidate
                break
            }
            index--
        }
        child?.let {
            v.removeAllViews()
            v.addView(it)
        }
    }

    fun setOnCardClickListener(listener: View.OnClickListener?) {
        z = listener
    }
}
