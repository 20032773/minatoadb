package org.adaway.helper

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

object ThemeHelper {
    @JvmStatic
    fun applyTheme(context: Context) {
        AppCompatDelegate.setDefaultNightMode(PreferenceHelper.getDarkThemeMode(context))
    }
}
