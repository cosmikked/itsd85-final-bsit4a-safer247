package com.safer247.mobile.ui.navigation

/**
 * Every screen in PRD §8.1 as a route string. Plain strings are used on purpose: it avoids adding
 * the serialization plugin just for type-safe routes, and there are only a dozen screens.
 *
 * `Report` has two steps. There is no Sending screen: a message goes out from the Feed, where its own
 * row shows Sending, then Sent. The lock-screen notification (S12) is a notification, not a route.
 */
object Routes {
    const val Onboarding = "onboarding" // M.5: scan the card (prototype O1)
    const val OnboardingManual = "onboarding/manual" // M.5: type the call sign (O2)
    const val OnboardingConfirm = "onboarding/confirm" // M.5: "You're set up" (O3)
    const val Feed = "feed" // M.6: ALL / REPORTS are tabs inside the feed, not routes
    const val Beacon = "beacon" // M.10
    const val Setup = "setup" // M.12
    const val Find = "find" // M.12
    const val QuickMessage = "quick-message" // M.8
    const val ReportType = "report/type" // M.9, step 1 of 2
    const val ReportDescribe = "report/describe" // M.9, step 2 of 2

    const val ReportDetail = "reports/{id}" // M.6
    const val SentMessage = "sent/{id}" // M.11

    fun reportDetail(id: String) = "reports/$id"
    fun sentMessage(id: String) = "sent/$id"

    /** Destinations that show the bottom navigation. */
    val topLevel = setOf(Feed, Beacon, Setup)
}
