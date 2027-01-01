package com.bellatrixos.app_settings

import android.content.Context
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.view.animation.AnimationUtils
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bellatrixos.app_browser.utils.SuggestionClick
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentTransaction
import com.bellatrixos.AppExecutors
import com.bellatrixos.R
import com.bellatrixos.UIFragment
import com.bellatrixos.app_settings.searchbar.SuggestionAdapter
import com.bellatrixos.app_settings.searchbar.SuggestionItems
import com.bellatrixos.app_settings.utils.SFragment
import com.bellatrixos.database.SharedPrefs
import com.bellatrixos.theme.AccentTheme
import com.bellatrixos.interfaces.BackPressHandler
import com.bellatrixos.interfaces.MainActivityIn
import com.bellatrixos.widgets.BtnRelativeLayout
import com.bellatrixos.widgets.FloatingLayout
import com.bellatrixos.widgets.NoUnderlineClickableSpan
import com.bellatrixos.widgets.UISplashLayout
import com.bellatrixos.widgets.UITitleBarSearch
import com.bellatrixos.windows.Window
import com.bellatrixos.windows.WindowSize
import com.bellatrixos.windows.Windows
import com.bellatrixos.windows.installed_apps.models.InstalledApp
import java.util.Stack

/** Pengaturan sistem. */
class UISettings : UIFragment(), UINavigator.BreadcrumbCallback, BackPressHandler {
    @JvmField var A0: InstalledApp? = null
    @JvmField var B0: View? = null
    @JvmField var C0: MainActivityIn? = null
    @JvmField var D0: LinearLayout? = null
    @JvmField var E0: UISplashLayout? = null
    @JvmField var F0: RelativeLayout? = null
    @JvmField var G0: ImageButton? = null
    @JvmField var H0: ImageView? = null
    @JvmField var I0: TextView? = null
    @JvmField var J0: TextView? = null
    @JvmField var N0: ViewStub? = null
    @JvmField var O0: ScrollView? = null
    @JvmField var u0: Context? = null
    @JvmField var v0: Int = 0
    @JvmField var w0: View? = null
    @JvmField var x0: ScrollView? = null
    @JvmField var y0: UITitleBarSearch? = null
    @JvmField var z0: FloatingLayout? = null
    @JvmField val K0: Window = Window(0)
    @JvmField val L0: Stack<Int> = Stack()
    @JvmField val M0: HashMap<Int, Int> = HashMap()
    @JvmField var P0: Boolean = true
    @JvmField var Q0: Int = -1

    override fun onDestroyView() {
        super.onDestroyView()
        L0.clear()
        if (B0 != null) {
            G0?.setOnClickListener(null)
            B0?.setOnClickListener(null)
        }
        K0.f4870e = null
    }

    override fun onDestroy() {
        super.onDestroy()
        C0 = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("prev_page_index", Q0)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val activity = C0 ?: return
        WindowSize.e(view, z0, K0, y0 ?: view, activity, this)
        A0 = Windows.d(K0, "UISettings")
        if (savedInstanceState != null) {
            E0?.visibility = View.GONE
        }
        L0.push(0)
        I0?.highlightColor = 0

        val context = u0 ?: return
        UINavigator.f4706a = ContextCompat.getColorStateList(context, R.color.ui_settings_heading_color)
        val navItems = context.resources.getStringArray(R.array.settings_nav_items)
        val navSub = context.resources.getStringArray(R.array.settings_nav_sub_items)
        UINavigator.b = navItems[0]
        UINavigator.aboutTitle = navItems[10]
        UINavigator.linuxTitle = navItems[1]
        UINavigator.codingAgentsTitle = navItems[2]
        UINavigator.c = navItems[3]
        UINavigator.f4707d = navItems[4]
        UINavigator.f4708e = navItems[5]
        UINavigator.f4709f = navItems[6]
        UINavigator.g = navItems[7]
        UINavigator.f4710h = navItems[8]
        UINavigator.f4711i = navItems[9]
        UINavigator.j = navSub[0]
        UINavigator.l = context.getString(R.string.settings_system_sound)
        UINavigator.f4712k = navSub[1]
        UINavigator.m = context.getString(R.string.settings_system_mouse)
        UINavigator.f4713n = navSub[2]
        UINavigator.o = navSub[3]
        UINavigator.p = navSub[4]
        UINavigator.q = navSub[5]
        UINavigator.r = navSub[6]
        UINavigator.s = navSub[7]
        UINavigator.t = navSub[8]
        UINavigator.u = navSub[9]
        UINavigator.v = navSub[10]
        UINavigator.w = navSub[11]
        UINavigator.x = navSub[12]
        UINavigator.y = context.getString(R.string.settings_nav_sub_item_typing)
        UINavigator.licensesTitle = context.getString(R.string.settings_licenses)
        UINavigator.packagesTitle = context.getString(R.string.settings_packages)
        UINavigator.permissionsTitle = context.getString(R.string.settings_permissions)

        AppExecutors.c().postDelayed({ delayedSetup(view, savedInstanceState) }, 500L)
        if (K0.c != 0) {
            WindowSize.d(view, z0, K0)
            val layout = z0
            if (layout != null) WindowSize.f(layout, y0, 1)
        }
        z0?.setOnFocusListener(FocusResizeListener(view))
    }

    override fun b(): Boolean {
        if (L0.isEmpty()) return false
        if (L0.size > 1) {
            p0(L0.pop(), false, null)
        } else {
            C0?.A(tag ?: "")
        }
        return true
    }

    override fun f0(): Boolean = P0

    override fun i0(z: Boolean) {
        z0?.setBlurEnabled(z)
    }

    override fun j0(z: Boolean) {
        val layout = z0 ?: return
        layout.setFocusState(z)
        P0 = z
    }

    override fun k0(str: String?) {
        AppExecutors.c().postDelayed({
            val path = str ?: return@postDelayed
            val parts = UINavigation.a(path)
            p0(parts[0], true, displayedListener(parts[1]))
        }, 204L)
    }

    override fun o0() {
        z0?.invalidate()
    }





    override fun onAttach(context: Context) {
        super.onAttach(context)
        if (context is MainActivityIn) C0 = context
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val view = inflater.inflate(R.layout.settings, container, false)
        w0 = view
        c0 = view
        val floating = view.findViewById<FloatingLayout>(R.id.main_view_settings)
        z0 = floating
        WindowSize.a(floating, K0.c)
        val context = view.context
        u0 = context
        C0 = context as? MainActivityIn
        v0 = context.resources.configuration.orientation
        y0 = view.findViewById(R.id.titleBar)
        E0 = view.findViewById(R.id.ui_splash)
        I0 = view.findViewById(R.id.page_heading)
        F0 = view.findViewById(R.id.uiTitleTxtLayout)
        D0 = view.findViewById(R.id.settings_content)
        N0 = view.findViewById(R.id.settings_nav_stub)
        B0 = view.findViewById(R.id.collapsibleNavOverlay)
        G0 = view.findViewById(R.id.btn_collapse_nav)
        x0 = view.findViewById(R.id.content_scroll)
        return view
    }

    override fun c0(): String? = "Settings"
    override fun d0(): String? = "com.bellatrixos.app_settings"

    // ------------------------------------------------------------------
    // Helper sintetis (`i.b`–`i.f`, `f.i`, `a.i`, ...)
    // ------------------------------------------------------------------



    /** i.c — klik item nav, saran pencarian, tap jendela, dan aksi breadcrumb. */
    internal inner class NavClickHandler :
        UINavigation.OnNavItemSelected,
        UITitleBarSearch.OnSearchSuggestionClickListener,
        FloatingLayout.OnWindowTapListener,
        UINavigator.ClickAction {
        override fun a(i2: Int) {
            q0(i2)
            val scroll = O0 ?: return
            val overlay = B0 ?: return
            if (overlay.visibility == View.VISIBLE && scroll.visibility == View.VISIBLE) {
                scroll.startAnimation(UINavigation.c)
                AppExecutors.c().postDelayed({
                    scroll.visibility = View.GONE
                    overlay.visibility = View.GONE
                    scroll.translationZ = -1.0f
                }, 120L)
            }
        }

        override fun b(str: String) {
            val parts = UINavigation.a(str)
            p0(parts[0], true, displayedListener(parts[1]))
        }

        override fun c() {
            val search = y0 ?: return
            if (!search.w.isFocused) return
            z0?.requestFocus()
            val imm = u0?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(z0?.windowToken, 0)
        }

        override fun d(i2: Int) {
            p0(i2, true, null)
        }
    }

    /** i.f — fokus jendela dan perubahan ukuran. */
    internal inner class FocusResizeListener(private val view: View) :
        FloatingLayout.OnAppFocusListener,
        Window.OnResizeStateChangeListener {
        override fun a() {
            view.bringToFront()
            C0?.d(this@UISettings)
            z0?.setFocusState(true)
            P0 = true
        }

        override fun b(i2: Int) {
            WindowSize.d(view, z0, K0)
            val layout = z0 ?: return
            WindowSize.f(layout, y0, i2)
            WindowSize.g(i2, "UISettings", A0)
            if (UISettingsManager.f4714a != 0 && v0 == 1) {
                if (i2 != 0) {
                    val list = D0
                    val scroll = O0
                    val button = G0
                    if (list != null && scroll != null && button != null) UISettingsManager.a(list, scroll, button)
                } else {
                    val scroll = O0
                    val button = G0
                    scroll?.visibility = View.VISIBLE
                    scroll?.translationZ = 0.0f
                    button?.visibility = View.GONE
                    val list = D0
                    val lp = list?.layoutParams as? ConstraintLayout.LayoutParams
                    if (lp != null) {
                        lp.horizontalWeight = 0.75f
                        list.layoutParams = lp
                    }
                    val sp = scroll?.layoutParams
                    if (sp != null) {
                        sp.width = 0
                        scroll.layoutParams = sp
                    }
                }
            }
        }
    }

    /** i.e — tombol resize / close / minimize pada title bar. */
    internal inner class TitleBarButtonHandler(private val mode: Int) : View.OnClickListener {
        override fun onClick(v: View) {
            when (mode) {
                0 -> { val scroll = O0 ?: return; val overlay = B0 ?: return; UINavigation.c(true, scroll, overlay) }
                1 -> { val scroll = O0 ?: return; val overlay = B0 ?: return; UINavigation.c(false, scroll, overlay) }
                2 -> WindowSize.c(K0)
                3 -> C0?.P(this@UISettings)
                else -> C0?.A(tag ?: "")
            }
        }
    }

    /** i.c.c — menutup keyboard saat mengetuk jendela. */
    internal inner class WindowTapHandler : FloatingLayout.OnWindowTapListener {
        override fun c() {
            val search = y0 ?: return
            if (!search.w.isFocused) return
            z0?.requestFocus()
            val imm = u0?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(z0?.windowToken, 0)
        }
    }

}
