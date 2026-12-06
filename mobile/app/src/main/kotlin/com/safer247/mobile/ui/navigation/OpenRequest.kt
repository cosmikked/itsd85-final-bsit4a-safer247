package com.safer247.mobile.ui.navigation

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where a tapped notification wants the app to go. [MainActivity] turns the notification's intent into a
 * request here, and [AppNav] carries it out (once) when the navigation is ready, which also covers a cold start
 * from the lock screen. The extras are removed from the intent after reading so a rotation does not repeat it.
 */
object OpenRequest {

    const val EXTRA_TARGET = "com.safer247.mobile.extra.TARGET"
    const val EXTRA_MESSAGE_ID = "com.safer247.mobile.extra.MESSAGE_ID"
    const val TARGET_FEED = "feed"
    const val TARGET_REPORT = "report"

    sealed interface Target {
        data object Feed : Target
        data class Report(val messageId: Long) : Target
    }

    private val _target = MutableStateFlow<Target?>(null)
    val target: StateFlow<Target?> = _target.asStateFlow()

    fun fromIntent(intent: Intent?) {
        val kind = intent?.getStringExtra(EXTRA_TARGET) ?: return
        val id = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
        intent.removeExtra(EXTRA_TARGET)
        intent.removeExtra(EXTRA_MESSAGE_ID)
        _target.value = when {
            kind == TARGET_REPORT && id >= 0 -> Target.Report(id)
            kind == TARGET_FEED -> Target.Feed
            else -> null
        }
    }

    fun consume() {
        _target.value = null
    }
}
