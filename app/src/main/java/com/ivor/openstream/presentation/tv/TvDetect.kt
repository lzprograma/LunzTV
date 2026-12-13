package com.ivor.openstream.presentation.tv

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.ivor.openstream.BuildConfig

/** TV detection with a fallback for generic AOSP boxes whose vendor firmware omits Leanback flags. */
object TvDetect {
    fun isTv(context: Context): Boolean {
        if (BuildConfig.TV_BOX_EDITION) return true

        val pm = context.packageManager
        if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return true
        if (pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION)) return true

        val uiMode = (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)
            ?.currentModeType ?: Configuration.UI_MODE_TYPE_UNDEFINED
        if (uiMode == Configuration.UI_MODE_TYPE_TELEVISION) return true

        // Some generic AOSP TV boxes expose no Leanback/Television feature. A large display
        // without touch input and with a D-pad/keyboard is a practical TV fallback.
        val hasTouch = pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        val hasDpad = pm.hasSystemFeature(PackageManager.FEATURE_DPAD)
        val hasKeyboard = context.resources.configuration.keyboard != Configuration.KEYBOARD_NOKEYS
        val screenSize = context.resources.configuration.screenLayout and
            Configuration.SCREENLAYOUT_SIZE_MASK
        val largeDisplay = screenSize >= Configuration.SCREENLAYOUT_SIZE_LARGE

        return !hasTouch && (hasDpad || hasKeyboard || largeDisplay)
    }

    /** Honor the system animator scale: no focus zoom when the user disabled animation. */
    fun animationsEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        ) != 0f
    }.getOrDefault(true)
}

/** Remembers whether this device is a TV; the TV Box edition is always TV-first. */
@Composable
fun rememberTvMode(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember { TvDetect.isTv(context) }
}
