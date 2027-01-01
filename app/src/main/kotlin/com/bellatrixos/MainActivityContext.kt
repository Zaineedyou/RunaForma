package com.bellatrixos

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import com.bellatrixos.database.SharedPrefs
import com.bellatrixos.theme.ColorMode
import com.bellatrixos.variables.Global
import java.util.Locale

/** The configured context attachBaseContext installs: the picked orientation and language, the night mode and interface scale applied. */
internal fun MainActivity.configuredContext(newBase: Context): Context {
    var context = newBase
    this.X = context
    var i2 = context.resources.configuration.orientation
    if (SharedPrefs.f4755a == null) {
        SharedPrefs.f4755a = context.applicationContext.getSharedPreferences("SettingsPrefs", 0)
    }
    val sharedPreferences = SharedPrefs.f4755a
    val string = sharedPreferences?.getString("language_code", "default") ?: "default"
    val i4 = sharedPreferences?.getInt("system_display_orientation", 1) ?: 1
    if (i4 == 1) {
        i2 = 2
    } else if (i4 == 2) {
        i2 = 1
    } else if (i4 == 3) {
        i2 = 2
    }
    val configuration = Configuration(context.resources.configuration)
    configuration.orientation = i2
    ColorMode.applyNightMode()
    if (string != "default" || Global.f4841i) {
        Global.f4841i = false
        val locale: Locale = if (string.contains("-")) {
            val parts = string.split("-")
            Locale(parts[0], if (parts.size > 1) parts[1] else "")
        } else {
            if (Build.VERSION.SDK_INT >= 24) {
                Locale(string, Resources.getSystem().configuration.locales[0].country)
            } else {
                @Suppress("DEPRECATION")
                Locale(string, Resources.getSystem().configuration.locale.country)
            }
        }
        Locale.setDefault(locale)
        configuration.setLocale(locale)
    }
    applyInterfaceScale(context, configuration, i2)
    return context.createConfigurationContext(configuration)
}
