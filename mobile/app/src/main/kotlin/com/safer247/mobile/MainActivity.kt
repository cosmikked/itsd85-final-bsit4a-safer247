package com.safer247.mobile

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import com.safer247.mobile.radio.RadioForegroundService
import com.safer247.mobile.radio.RadioRepository
import com.safer247.mobile.ui.navigation.OpenRequest
import com.safer247.mobile.ui.navigation.AppNav
import com.safer247.mobile.ui.theme.Safer247Theme

/**
 * Single activity: the theme plus the navigation graph. Every screen lives in `ui/`.
 *
 * The class name and package stay the same because the manifest launcher entry and the radio
 * service's notification tap-intent both point at `com.safer247.mobile.MainActivity`.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Hand off from the launch splash theme to the regular light app theme before inflating content.
        setTheme(R.style.Theme_Safer247)
        super.onCreate(savedInstanceState)
        // Edge-to-edge with DARK system bar icons: the app is light, so white icons vanish.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        // A notification that started the app: remember where it wants to go (not again after a rotation).
        if (savedInstanceState == null) OpenRequest.fromIntent(intent)
        setContent {
            Safer247Theme {
                AppNav()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        OpenRequest.fromIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        RadioRepository.setAppInForeground(true)
        // Everything in the shade is now in front of the user: clear the stack.
        RadioForegroundService.clearAlerts(this)
    }

    override fun onStop() {
        RadioRepository.setAppInForeground(false)
        super.onStop()
    }
}
