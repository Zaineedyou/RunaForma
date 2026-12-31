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

/** Navigasi ke halaman pengaturan [i2], menyimpan posisi scroll halaman sebelumnya. */
fun UISettings.p0(i2: Int, z: Boolean, onFragmentDisplayedListener: UINavigator.OnFragmentDisplayedListener?) {
    if (Q0 != -1) {
        M0[Q0] = x0?.scrollY ?: 0
    }
    val fragment = UINavigator.a(i2, F0) ?: return
    val manager = childFragmentManager
    val toBack = Q0 > i2
    val delay = if (i2 <= 10) 64L else 204L
    AppExecutors.c().postDelayed({
        if (manager.isStateSaved) return@postDelayed
        val tx: FragmentTransaction = manager.beginTransaction()
        if (i2 <= 10 || toBack) {
            tx.setCustomAnimations(
                R.anim.settings_page_enter_from_left,
                R.anim.settings_page_exit_to_right,
                R.anim.settings_page_enter_from_right,
                R.anim.settings_page_exit_to_left
            )
        } else {
            tx.setCustomAnimations(
                R.anim.settings_page_enter_from_right,
                R.anim.settings_page_exit_to_left,
                R.anim.settings_page_enter_from_left,
                R.anim.settings_page_exit_to_right
            )
        }
        tx.replace(R.id.content_frame, fragment, null)
        Windows.i(manager, tx)
        manager.executePendingTransactions()
        val listener = onFragmentDisplayedListener
        if (listener != null && fragment is SFragment) {
            fragment.s0 = Runnable { listener.a() }
        }
    }, delay)
    if (z) {
        L0.push(Q0)
    }
    Q0 = i2
    AppExecutors.c().postDelayed({
        val saved = M0[i2] ?: 0
        x0?.scrollTo(0, saved)
    }, delay)
    UINavigation.b(i2)
    I0?.text = UINavigator.b(i2)
}

/** Navigasi "cepat" tanpa animasi geser (dipakai nav radio). */
fun UISettings.q0(i2: Int) {
    if (i2 < 0) return
    UINavigator.a(i2, F0)?.let { fragment ->
        if (Q0 != -1) L0.push(Q0)
        UINavigation.b(i2)
        Q0 = i2
        val manager = childFragmentManager
        val tx = manager.beginTransaction()
        tx.setCustomAnimations(R.anim.settings_page_change, 0, R.anim.settings_page_change, 0)
        tx.replace(R.id.content_frame, fragment, null)
        Windows.i(manager, tx)
    }
    I0?.text = UINavigator.b(i2)
}

/** Menjadikan bagian breadcrumb dapat diklik. */
fun UISettings.s0(str: String?, i2: Int) {
    val textView = I0 ?: return
    val source = str ?: return
    val parts = source.split("  ›  ")
    val spannable = SpannableString(textView.text)
    var index = 0
    var startFrom = 0
    while (index < parts.size - 1) {
        val prefix = parts[index] + "  ›  "
        val start = textView.text.toString().indexOf(prefix, startFrom)
        if (start < 0) break
        val end = start + prefix.length
        spannable.setSpan(
            NoUnderlineClickableSpan(View.OnClickListener { p0(i2, true, null) }, UINavigator.f4706a!!),
            start,
            end,
            Spanned.SPAN_INCLUSIVE_EXCLUSIVE
        )
        index++
        startFrom = end
    }
    textView.text = spannable
    textView.movementMethod = LinkMovementMethod.getInstance()
}

/** Menyiapkan navigasi samping (radio, header pengguna, tombol collapse). */
fun UISettings.t0() {
    val context = u0 ?: return
    UISettingsManager.b = context.resources.getDimensionPixelSize(R.dimen.settings_collapsible_nav_width)
    val integer = context.resources.getInteger(R.integer.settings_display_mounted_device)
    UISettingsManager.f4714a = integer
    if (v0 == 1 && (K0.c != 0 || integer == 0)) {
        val list = D0
        val scroll = O0
        val button = G0
        if (list != null && scroll != null && button != null) UISettingsManager.a(list, scroll, button)
    }

    val scroll = O0 ?: return
    // Display order: System, Linux, Coding Agents, then the rest. Page ids stay the
    // same so saved paths, search suggestions and deep links keep working.
    UINavigation.f4705a = arrayOf(
        scroll.findViewById(R.id.nav_system),
        scroll.findViewById(R.id.nav_linux),
        scroll.findViewById(R.id.nav_coding_agents),
        scroll.findViewById(R.id.nav_bluetooth),
        scroll.findViewById(R.id.nav_personalize),
        scroll.findViewById(R.id.nav_apps),
        scroll.findViewById(R.id.nav_accounts),
        scroll.findViewById(R.id.nav_time_lang),
        scroll.findViewById(R.id.nav_privacy),
        scroll.findViewById(R.id.nav_updates),
        scroll.findViewById(R.id.nav_about)
    )
    val pageIds = intArrayOf(1, 9, 10, 2, 3, 4, 5, 6, 7, 8, 18)
    val navItems = context.resources.getStringArray(R.array.settings_nav_items)
    val handler = NavClickHandler()
    for (i in UINavigation.f4705a!!.indices) {
        val button = UINavigation.f4705a!![i]
        button.setText(navItems[i])
        button.setOnClickListener(View.OnClickListener { handler.a(pageIds[i]) })
    }
    (scroll.findViewById<View>(R.id.header_user) as? BtnRelativeLayout)?.setOnClickListener {
        handler.a(5)
    }
    J0 = scroll.findViewById(R.id.device_user_name)
    H0 = scroll.findViewById(R.id.device_user_img)
    if (H0 != null && C0 != null) {
        H0?.clipToOutline = true
        H0?.setImageDrawable(C0?.U())
    }
    J0?.text = SharedPrefs.f4755a?.getString("system_user_name", "This PC")
    G0?.setOnClickListener(navToggle(true))
    B0?.setOnClickListener(navToggle(false))
    z0?.setOnWindowTapListener(WindowTapHandler())
}

internal fun UISettings.displayedListener(viewId: Int) = UINavigator.OnFragmentDisplayedListener {
    if (viewId == -1) return@OnFragmentDisplayedListener
    val root = c0 ?: return@OnFragmentDisplayedListener
    val target = root.findViewById<View>(viewId) ?: return@OnFragmentDisplayedListener
    target.post {
        x0?.smoothScrollTo(0, target.top)
        target.postDelayed({ target.requestFocus() }, 260L)
    }
}

internal fun UISettings.navToggle(expand: Boolean) = View.OnClickListener {
    val scroll = O0 ?: return@OnClickListener
    val overlay = B0 ?: return@OnClickListener
    UINavigation.c(expand, scroll, overlay)
}

/** Setup panel navigasi yang dijalankan 500 ms setelah view dibuat. */
internal fun UISettings.delayedSetup(view: View, bundle: Bundle?) {
    if (!isAdded) return
    val context = u0 ?: return
    if (UINavigation.b == null) {
        UINavigation.b = AnimationUtils.loadAnimation(context, R.anim.settings_nav_expand)
    }
    if (UINavigation.c == null) {
        UINavigation.c = AnimationUtils.loadAnimation(context, R.anim.settings_nav_collapse)
    }
    E0?.a(bundle)

    val stub = N0
    if (stub != null) {
        stub.setOnInflateListener { _, inflated ->
            O0 = inflated.findViewById(R.id.settings_navigation)
            AccentTheme.applySettingsNav(O0)
            t0()
        }
        stub.inflate()
    } else {
        O0 = w0?.findViewById(R.id.settings_navigation)
        if (O0 != null) {
            AccentTheme.applySettingsNav(O0)
            t0()
        }
    }

    if (bundle == null) {
        val args = arguments
        val parts = if (args == null) intArrayOf(1, -1) else UINavigation.a(args.getString("path", "1"))
        if (parts[0] <= 10) {
            q0(parts[0])
        } else {
            p0(parts[0], false, displayedListener(parts[1]))
        }
    } else {
        val index = bundle.getInt("prev_page_index", 1)
        Q0 = index
        UINavigation.b(index)
        val title = UINavigator.b(index) ?: ""
        I0?.text = title
        if (title.contains("›")) s0(title, index)
    }

    K0.f4870e = FocusResizeListener(view)
    y0?.v?.post {
        val search = y0 ?: return@post
        if (search.w.width != 0) {
            val padding = Math.round(12 * search.resources.displayMetrics.density) * 2
            search.w.visibility = if (search.y.left - search.u.right < search.w.measuredWidth + padding) View.GONE else View.VISIBLE
        }
    }
    y0?.setResizeBtnListener(TitleBarButtonHandler(2))
    y0?.setCloseBtnListener(TitleBarButtonHandler(3))
    y0?.setMinimizeBtnListener(TitleBarButtonHandler(4))

    val search = y0 ?: return
    val suggestions = SuggestionAdapter(context, SuggestionItems.a(context))
    search.w.dropDownVerticalOffset = context.resources.getDimensionPixelSize(R.dimen.ui_0_4dp)
    search.w.setAdapter(suggestions)
    search.w.onItemClickListener = SuggestionClick(1, search)
    suggestions.u = SuggestionAdapter.OnResultsStateListener { hasResults -> search.w.isActivated = hasResults }
    search.setOnSearchSuggestionClickListener(NavClickHandler())
}
