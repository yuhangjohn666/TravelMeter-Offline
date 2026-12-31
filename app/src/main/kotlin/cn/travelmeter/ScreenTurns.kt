package cn.travelmeter

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/** The current activity alone owns the user's manual choice. No motion listener. */
internal class ScreenTurns(private val activity: Activity) {
    private val managed get() = activity.isInMultiWindowMode || activity.isInPictureInPictureMode

    fun updateWindow() {
        val orientation = activity.requestedOrientation
        if (managed) {
            if (orientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else if (orientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        }
    }

    fun toggle() {
        if (managed) {
            (activity.application as MeterApp).message("分屏时方向由系统管理，请在全屏下切换")
            return
        }
        activity.requestedOrientation = if (isWide(activity.resources.configuration.orientation))
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }
}

private fun isWide(orientation: Int) = orientation == Configuration.ORIENTATION_LANDSCAPE

@Composable
internal fun turnIcon() = if (isWide(LocalConfiguration.current.orientation)) Symbol.Portrait else Symbol.Landscape

internal val Symbol.turnLabel get() = if (this == Symbol.Portrait) "切换到竖屏" else "切换到横屏"
