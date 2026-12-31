package com.bellatrixos.app_settings.fragments

import android.view.View
import com.bellatrixos.app_settings.p0
import com.bellatrixos.app_settings.q0
import com.bellatrixos.app_settings.s0
import com.bellatrixos.app_settings.t0

/** Klik kartu pada pengaturan personalisasi. */
class PersonalizeCardClick(@JvmField val v: UIPersonalize, @JvmField val u: Int) : View.OnClickListener {
    override fun onClick(view: View) {
        val settings = v.t0 ?: return
        when (u) {
            0 -> settings.p0(33, true, null)
            1 -> settings.p0(32, true, null)
            2 -> settings.p0(31, true, null)
            3 -> settings.p0(34, true, null)
            4 -> v.a0("theme1")
            else -> v.a0("theme2")
        }
    }
}
