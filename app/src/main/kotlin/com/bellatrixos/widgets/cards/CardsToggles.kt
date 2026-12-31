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


/** Kartu pengaturan dengan switch. */
class UISettingsCardSwitch @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a) {
    @JvmField val u: ImageView
    @JvmField val v: SwitchCompat
    @JvmField val w: TextView
    @JvmField val x: TextView
    @JvmField val y: RelativeLayout

    init {
        (c.getSystemService("layout_inflater") as LayoutInflater).inflate(R.layout.widget_card_switch, this, true)
        y = findViewById(R.id.btn_ui_card)
        u = findViewById(R.id.img_ui_card)
        w = findViewById(R.id.title_ui_card)
        x = findViewById(R.id.subtitle_ui_card)
        v = findViewById(R.id.switch_ui_card)
        CustomAccent.applySwitchTint(v)
        val array = c.obtainStyledAttributes(a, R.styleable.f4635k)
        try {
            val icon = array.getResourceId(2, 0)
            val type = array.getInt(0, 0)
            val title = array.getText(4)
            val subtitle = array.getText(3)
            if (type != 0) {
                if (type == 1) {
                    y.setBackgroundResource(R.drawable.ui_settings_card_header)
                } else if (type == 2) {
                    y.setBackgroundResource(R.drawable.ui_settings_card_footer)
                } else if (type == 3) {
                    y.setBackgroundResource(R.drawable.ui_settings_card_body)
                }
            }
            if (icon != 0) u.setImageResource(icon)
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

    override fun setActivated(z2: Boolean) {
        super.setActivated(z2)
        if (z2) {
            v.isActivated = true
            postDelayed(f(this@UISettingsCardSwitch, 0), 850L)
        }
    }

    override fun setEnabled(z: Boolean) {
        super.setEnabled(z)
        v.isEnabled = z
        y.isEnabled = z
        y.alpha = if (z) 1.0f else 0.6f
    }

    fun setImage(i2: Int) {
        u.setImageResource(i2)
    }

    fun setOnSwitchCheckedChangeListener(listener: CompoundButton.OnCheckedChangeListener?) {
        v.setOnCheckedChangeListener(listener)
    }

    fun setSubtitle(text: CharSequence?) {
        if (text == null) {
            a()
        } else {
            x.visibility = View.VISIBLE
            x.text = text
        }
    }

    fun setSwitchChecked(z: Boolean) {
        v.isChecked = z
    }

    fun setSwitchVisible(z: Boolean) {
        v.visibility = if (z) View.VISIBLE else View.GONE
    }

    fun setTitle(text: CharSequence?) {
        w.text = text
    }
}

/** Versi ringkas dari kartu switch. */
class UISettingsCardSwitchCompact @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a) {
    @JvmField val u: SwitchCompat
    @JvmField val v: TextView
    @JvmField val w: View

    init {
        (c.getSystemService("layout_inflater") as LayoutInflater).inflate(R.layout.widget_card_switch_compact, this, true)
        w = findViewById(R.id.btn_ui_card)
        v = findViewById(R.id.title_ui_card)
        u = findViewById(R.id.switch_ui_card)
        val array = c.obtainStyledAttributes(a, R.styleable.f4635k)
        try {
            val type = array.getInt(0, 0)
            val title = array.getText(4)
            if (type != 0) {
                if (type == 1) {
                    w.setBackgroundResource(R.drawable.ui_settings_card_header)
                } else if (type == 2) {
                    w.setBackgroundResource(R.drawable.ui_settings_card_footer)
                } else if (type == 3) {
                    w.setBackgroundResource(R.drawable.ui_settings_card_body)
                }
            }
            if (title != null) v.text = title
        } finally {
            array.recycle()
        }
        AccentTheme.applyCard(w)
        CustomAccent.applySwitchTint(u)
    }

    override fun setActivated(z2: Boolean) {
        super.setActivated(z2)
        if (z2) {
            u.isActivated = true
            postDelayed(g(this@UISettingsCardSwitchCompact, 0), 850L)
        }
    }

    override fun setEnabled(z: Boolean) {
        super.setEnabled(z)
        u.isEnabled = z
        w.isEnabled = z
        w.alpha = if (z) 1.0f else 0.6f
    }

    fun setOnSwitchCheckedChangeListener(listener: CompoundButton.OnCheckedChangeListener?) {
        u.setOnCheckedChangeListener(listener)
    }

    fun setSwitchChecked(z: Boolean) {
        u.isChecked = z
    }

    fun setSwitchVisible(z: Boolean) {
        u.visibility = if (z) View.VISIBLE else View.GONE
    }

    fun setTitle(text: CharSequence?) {
        v.text = text
    }
}

/** Update listener untuk animasi tinggi kartu collapse. */
class b(@JvmField val b: UISettingsCardCollapse, @JvmField val f4859a: Int) : ValueAnimator.AnimatorUpdateListener {
    override fun onAnimationUpdate(animation: ValueAnimator) {
        val height = animation.animatedValue as Int
        val lp = b.v.layoutParams
        lp.height = height
        b.v.layoutParams = lp
    }
}

/** Runnable efek aktif untuk spinner. */
class d(@JvmField val v: UISettingsCardSpinner, @JvmField val u: Int) : Runnable {
    override fun run() {
        when (u) {
            0 -> {
                v.v.isActivated = false
                v.postDelayed(d(v, 1), 450L)
            }
            1 -> {
                v.v.isActivated = true
                v.postDelayed(d(v, 2), 650L)
            }
            else -> {
                v.v.isActivated = false
                v.isActivated = false
            }
        }
    }
}

/** Runnable efek aktif untuk spinner compact. */
class e(@JvmField val v: UISettingsCardSpinnerCompact, @JvmField val u: Int) : Runnable {
    override fun run() {
        when (u) {
            0 -> {
                v.v.isActivated = false
                v.postDelayed(e(v, 1), 450L)
            }
            1 -> {
                v.v.isActivated = true
                v.postDelayed(e(v, 2), 650L)
            }
            else -> {
                v.v.isActivated = false
                v.isActivated = false
            }
        }
    }
}

/** Runnable efek aktif untuk switch. */
class f(@JvmField val v: UISettingsCardSwitch, @JvmField val u: Int) : Runnable {
    override fun run() {
        when (u) {
            0 -> {
                v.v.isActivated = false
                v.postDelayed(f(v, 1), 450L)
            }
            1 -> {
                v.v.isActivated = true
                v.postDelayed(f(v, 2), 650L)
            }
            else -> {
                v.v.isActivated = false
                v.isActivated = false
            }
        }
    }
}

/** Runnable efek aktif untuk switch compact. */
class g(@JvmField val v: UISettingsCardSwitchCompact, @JvmField val u: Int) : Runnable {
    override fun run() {
        when (u) {
            0 -> {
                v.u.isActivated = false
                v.postDelayed(g(v, 1), 450L)
            }
            1 -> {
                v.u.isActivated = true
                v.postDelayed(g(v, 2), 650L)
            }
            else -> {
                v.u.isActivated = false
                v.isActivated = false
            }
        }
    }
}
