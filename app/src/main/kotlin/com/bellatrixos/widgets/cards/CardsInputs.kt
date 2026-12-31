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


/** Kartu pengaturan dengan progress bar. */
class UISettingsCardProgressBar @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a) {
    @JvmField val u: ProgressBar
    @JvmField val v: ImageView
    @JvmField val w: TextView
    @JvmField val x: TextView
    @JvmField val y: TextView

    init {
        (c.getSystemService("layout_inflater") as LayoutInflater).inflate(R.layout.widget_card_progressbar, this, true)
        val button = findViewById<View>(R.id.btn_ui_card)
        v = findViewById(R.id.img_ui_card)
        w = findViewById(R.id.title_ui_card)
        y = findViewById(R.id.progress_txt)
        x = findViewById(R.id.subtitle_ui_card)
        u = findViewById(R.id.progress_bar)
        val array = c.obtainStyledAttributes(a, R.styleable.f4632f)
        try {
            val icon = array.getResourceId(3, 0)
            val clickable = array.getBoolean(1, false)
            val title = array.getText(5)
            val subtitle = array.getText(4)
            if (clickable) {
                button.setBackgroundResource(R.drawable.ui_settings_card_clickable)
                val stub = findViewById<ViewStub>(R.id.stub_icon_end_ui_card)
                if (stub != null && stub.parent != null) stub.inflate()
            }
            if (icon != 0) v.setImageResource(icon)
            if (title != null) w.text = title
            if (subtitle != null) {
                x.text = subtitle
            } else if (x.visibility != View.GONE) {
                x.visibility = View.GONE
            }
        } finally {
            array.recycle()
        }
        AccentTheme.applyCard(findViewById<View>(R.id.btn_ui_card))
    }

    fun setImage(i2: Int) {
        v.setImageResource(i2)
    }

    fun setProgressMax(i2: Int) {
        u.max = i2
    }

    fun setProgressValue(i2: Int) {
        u.progress = i2
        y.text = i2.toString()
    }

    fun setSubtitle(text: CharSequence?) {
        if (text != null) {
            x.visibility = View.VISIBLE
            x.text = text
        } else if (x.visibility != View.GONE) {
            x.visibility = View.GONE
        }
    }

    fun setTitle(text: CharSequence?) {
        w.text = text
    }
}

/** Kartu pengaturan dengan seek bar. */
class UISettingsCardSeekBar @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a) {
    @JvmField val u: SeekBar
    @JvmField val v: ImageView
    @JvmField val w: TextView
    @JvmField val x: TextView
    @JvmField val y: TextView

    init {
        (c.getSystemService("layout_inflater") as LayoutInflater).inflate(R.layout.widget_card_seekbar, this, true)
        val button = findViewById<View>(R.id.btn_ui_card)
        v = findViewById(R.id.img_ui_card)
        w = findViewById(R.id.title_ui_card)
        x = findViewById(R.id.subtitle_ui_card)
        u = findViewById(R.id.seekBar)
        y = findViewById(R.id.progress_txt)
        u.thumbTintList = null
        val array = c.obtainStyledAttributes(a, R.styleable.g)
        try {
            val icon = array.getResourceId(3, 0)
            val clickable = array.getBoolean(1, false)
            val type = array.getInt(0, 0)
            val title = array.getText(5)
            val subtitle = array.getText(4)
            if (clickable) {
                button.setBackgroundResource(R.drawable.ui_settings_card_clickable)
                val stub = findViewById<ViewStub>(R.id.stub_icon_end_ui_card)
                if (stub != null && stub.parent != null) stub.inflate()
            }
            if (type != 0) {
                if (type == 1) {
                    button.setBackgroundResource(R.drawable.ui_settings_card_header)
                } else if (type == 2) {
                    button.setBackgroundResource(R.drawable.ui_settings_card_footer)
                } else if (type == 3) {
                    button.setBackgroundResource(R.drawable.ui_settings_card_body)
                }
            }
            if (icon != 0) v.setImageResource(icon)
            if (title != null) w.text = title
            if (subtitle != null) {
                x.text = subtitle
            } else if (x.visibility != View.GONE) {
                x.visibility = View.GONE
            }
        } finally {
            array.recycle()
        }
        AccentTheme.applyCard(findViewById<View>(R.id.btn_ui_card))
    }

    fun setImage(i2: Int) {
        v.setImageResource(i2)
    }

    fun setItemSeekBarChangeListener(listener: SeekBar.OnSeekBarChangeListener?) {
        u.setOnSeekBarChangeListener(listener)
    }

    fun setProgressMax(i2: Int) {
        u.max = i2
    }

    fun setProgressTxt(i2: Int) {
        y.text = i2.toString()
    }

    fun setProgressValue(i2: Int) {
        u.progress = i2
        y.text = i2.toString()
    }

    fun setSubtitle(text: CharSequence?) {
        if (text != null) {
            x.visibility = View.VISIBLE
            x.text = text
        } else if (x.visibility != View.GONE) {
            x.visibility = View.GONE
        }
    }

    fun setTitle(text: CharSequence?) {
        w.text = text
    }
}

/** Kartu pengaturan dengan spinner. */
class UISettingsCardSpinner @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a) {
    interface SpinnerCallback {
        fun c(i2: Int)
    }

    @JvmField var A: Boolean = true
    @JvmField val u: View
    @JvmField val v: Spinner
    @JvmField val w: ImageView
    @JvmField val x: TextView
    @JvmField val y: TextView
    @JvmField val z: Context

    init {
        z = c
        (c.getSystemService("layout_inflater") as LayoutInflater).inflate(R.layout.widget_card_spinner, this, true)
        u = findViewById(R.id.btn_ui_card)
        w = findViewById(R.id.img_ui_card)
        x = findViewById(R.id.title_ui_card)
        y = findViewById(R.id.subtitle_ui_card)
        v = findViewById(R.id.spinner_ui_card)
        val array = c.obtainStyledAttributes(a, R.styleable.f4633h)
        try {
            val icon = array.getResourceId(3, 0)
            val type = array.getInt(0, 0)
            val clickable = array.getBoolean(1, false)
            val title = array.getText(5)
            val subtitle = array.getText(4)
            if (clickable) {
                u.setBackgroundResource(R.drawable.ui_settings_card_clickable)
                val stub = findViewById<ViewStub>(R.id.stub_icon_end_ui_card)
                if (stub != null && stub.parent != null) stub.inflate()
            } else if (type != 0) {
                if (type == 1) {
                    u.setBackgroundResource(R.drawable.ui_settings_card_header)
                } else if (type == 2) {
                    u.setBackgroundResource(R.drawable.ui_settings_card_footer)
                } else if (type == 3) {
                    u.setBackgroundResource(R.drawable.ui_settings_card_body)
                }
            }
            if (icon != 0) w.setImageResource(icon)
            if (title != null) x.text = title
            if (subtitle != null) {
                y.text = subtitle
            } else if (y.visibility != View.GONE) {
                y.visibility = View.GONE
            }
        } finally {
            array.recycle()
        }
        AccentTheme.applyCard(u)
    }

    fun getSelectedPosition(): Int = v.selectedItemPosition

    override fun setActivated(z2: Boolean) {
        super.setActivated(z2)
        if (z2) {
            v.isActivated = true
            postDelayed(d(this@UISettingsCardSpinner, 0), 850L)
        }
    }

    fun setArray(i2: Int) {
        val adapter = UISpinnerAdapter(z, z.resources.getStringArray(i2))
        adapter.setDropDownViewResource(R.layout.ui_spinner_item)
        v.adapter = adapter
    }

    fun setImage(i2: Int) {
        w.setImageResource(i2)
    }

    fun setItemSelectListener(callback: SpinnerCallback?) {
        v.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                if (A) {
                    A = false
                    return
                }
                callback?.c(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>) {}
        }
    }

    fun setItemSelectedListener(listener: AdapterView.OnItemSelectedListener?) {
        v.onItemSelectedListener = listener
    }

    fun setOnCardClickListener(listener: View.OnClickListener?) {
        u.setOnClickListener(listener)
    }

    fun setSelection(i2: Int) {
        v.setSelection(i2)
    }

    fun setSubtitle(text: CharSequence?) {
        if (text != null) {
            y.visibility = View.VISIBLE
            y.text = text
        } else if (y.visibility != View.GONE) {
            y.visibility = View.GONE
        }
    }

    fun setTitle(text: CharSequence?) {
        x.text = text
    }

    fun setArray(items: Array<String>) {
        val adapter = UISpinnerAdapter(z, items)
        adapter.setDropDownViewResource(R.layout.ui_spinner_item)
        v.adapter = adapter
    }
}

/** Versi ringkas dari kartu spinner. */
class UISettingsCardSpinnerCompact @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a) {
    interface SpinnerCallback {
        fun c(i2: Int)
    }

    @JvmField val u: View
    @JvmField val v: Spinner
    @JvmField val w: TextView
    @JvmField val x: Context
    @JvmField var y: Boolean = true

    init {
        x = c
        (c.getSystemService("layout_inflater") as LayoutInflater).inflate(R.layout.widget_card_spinner_compact, this, true)
        u = findViewById(R.id.btn_ui_card)
        w = findViewById(R.id.title_ui_card)
        v = findViewById(R.id.spinner_ui_card)
        val array = c.obtainStyledAttributes(a, R.styleable.f4634i)
        try {
            val icon = array.getResourceId(1, 0)
            val type = array.getInt(0, 0)
            val title = array.getText(2)
            if (type == 1) {
                u.setBackgroundResource(R.drawable.ui_settings_card_header)
            } else if (type == 2) {
                u.setBackgroundResource(R.drawable.ui_settings_card_footer)
            }
            setImage(icon)
            if (title != null) w.text = title
        } finally {
            array.recycle()
        }
        AccentTheme.applyCard(u)
    }

    fun getSelectedPosition(): Int = v.selectedItemPosition

    override fun setActivated(z2: Boolean) {
        super.setActivated(z2)
        if (z2) {
            v.isActivated = true
            postDelayed(e(this@UISettingsCardSpinnerCompact, 0), 850L)
        }
    }

    fun setArray(i2: Int) {
        val adapter = UISpinnerAdapter(x, x.resources.getStringArray(i2))
        adapter.setDropDownViewResource(R.layout.ui_spinner_item)
        v.adapter = adapter
    }

    fun setImage(i2: Int) {
        w.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (i2 != 0) ContextCompat.getDrawable(x, i2) else null,
            null,
            null,
            null
        )
    }

    fun setItemSelectListener(callback: SpinnerCallback?) {
        v.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                if (y) {
                    y = false
                    return
                }
                callback?.c(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>) {}
        }
    }

    fun setItemSelectedListener(listener: AdapterView.OnItemSelectedListener?) {
        v.onItemSelectedListener = listener
    }

    fun setOnCardClickListener(listener: View.OnClickListener?) {
        u.setOnClickListener(listener)
    }

    fun setSelection(i2: Int) {
        v.setSelection(i2)
    }

    fun setTitle(text: CharSequence?) {
        w.text = text
    }

    fun setArray(items: Array<String>) {
        val adapter = UISpinnerAdapter(x, items)
        adapter.setDropDownViewResource(R.layout.ui_spinner_item)
        v.adapter = adapter
    }
}

/** Kartu pengaturan dengan teks spinner. */
class UISettingsCardSpinnerText @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a) {
    @JvmField val u: ImageView
    @JvmField val v: TextView
    @JvmField val w: TextView
    @JvmField val x: TextView

    init {
        (c.getSystemService("layout_inflater") as LayoutInflater).inflate(R.layout.widget_card_spinner_text, this, true)
        u = findViewById(R.id.img_ui_card)
        w = findViewById(R.id.title_ui_card)
        x = findViewById(R.id.subtitle_ui_card)
        v = findViewById(R.id.btn_download)
        val array = c.obtainStyledAttributes(a, R.styleable.j)
        try {
            val icon = array.getResourceId(2, 0)
            val title = array.getText(5)
            val subtitle = array.getText(4)
            val spinnerText = array.getText(3)
            if (icon != 0) {
                u.setImageResource(icon)
            } else {
                val lp = u.layoutParams as ViewGroup.MarginLayoutParams
                if (lp.width != 0) {
                    lp.width = 0
                    lp.setMarginEnd(0)
                    u.layoutParams = lp
                }
            }
            if (title != null) w.text = title
            x.setText(subtitle)
            x.visibility = if (subtitle == null) View.GONE else View.VISIBLE
            if (spinnerText != null) v.text = spinnerText
        } finally {
            array.recycle()
        }
        AccentTheme.applyCard(findViewById<View>(R.id.btn_ui_card))
    }

    fun setImage(i2: Int) {
        u.setImageResource(i2)
    }

    fun setOnCardClickListener(listener: View.OnClickListener?) {
        v.isEnabled = true
        v.setOnClickListener(listener)
    }

    fun setSpinnerText(text: CharSequence?) {
        v.text = text
    }

    fun setSubtitle(text: CharSequence?) {
        if (text != null) {
            x.visibility = View.VISIBLE
            x.text = text
        } else if (x.visibility != View.GONE) {
            x.visibility = View.GONE
        }
    }

    fun setTitle(text: CharSequence?) {
        w.text = text
    }
}
