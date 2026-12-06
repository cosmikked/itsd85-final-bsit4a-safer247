package com.safer247.mobile.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.safer247.mobile.identity.Identity
import com.safer247.mobile.identity.IdentityRepository
import com.safer247.mobile.identity.IdentityState
import com.safer247.mobile.ui.RadioCheckPanel
import com.safer247.mobile.ui.onboarding.ConfirmScreen
import com.safer247.mobile.ui.onboarding.ManualScreen
import com.safer247.mobile.ui.onboarding.ScanScreen
import kotlinx.coroutines.launch
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.BottomNav
import com.safer247.mobile.ui.components.BottomNavItem
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.components.SecondaryButton
import com.safer247.mobile.ui.components.SectionLabel
import com.safer247.mobile.ui.components.StatusStrip
import com.safer247.mobile.ui.components.TextAction
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

private val bottomItems = listOf(
    BottomNavItem("FEED", Routes.Feed),
    BottomNavItem("BEACON", Routes.Beacon),
    BottomNavItem("SETUP", Routes.Setup)
)

/**
 * The navigation skeleton (M.4c): every PRD §8.1 screen exists as a placeholder reachable the way
 * the real one will be, so later increments only replace a placeholder with the real screen.
 * No screen is more than two taps from the feed.
 */
@Composable
fun AppNav() {
    val context = LocalContext.current
    val repo = remember { IdentityRepository(context) }
    val identityState by repo.state.collectAsState(initial = IdentityState.Loading)

    // First launch starts on onboarding; a phone that already has an identity starts on the feed.
    // Decide once, from the first real read of the stored identity, then keep it fixed.
    var startRoute by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(identityState) {
        if (startRoute == null) {
            when (identityState) {
                IdentityState.Loading -> Unit
                IdentityState.None -> startRoute = Routes.Onboarding
                is IdentityState.Present -> startRoute = Routes.Feed
            }
        }
    }

    val start = startRoute
    if (start == null) {
        Box(Modifier.fillMaxSize().background(SaferColors.Screen)) // one blank frame while DataStore reads
        return
    }
    AppNavHost(repo = repo, identityState = identityState, startRoute = start)
}

@Composable
private fun AppNavHost(repo: IdentityRepository, identityState: IdentityState, startRoute: String) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val back: () -> Unit = { nav.popBackStack() }

    // A scan and the manual fallback end the same way: store the identity, then show the confirmation.
    // The confirmation shows the identity just saved, not the stored one, which updates a moment later.
    var justSaved by remember { mutableStateOf<Identity?>(null) }
    val saveIdentity: (Identity) -> Unit = { identity ->
        scope.launch {
            repo.save(identity)
            justSaved = identity
            nav.navigate(Routes.OnboardingConfirm)
        }
    }

    Scaffold(
        containerColor = SaferColors.Screen,
        bottomBar = {
            if (route != null && route in Routes.topLevel) {
                BottomNav(
                    items = bottomItems,
                    selectedRoute = route,
                    onSelect = { target ->
                        nav.navigate(target) {
                            popUpTo(Routes.Feed) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
        }
    ) { padding ->
        // No transition animation: in the field a screen change should be instant.
        NavHost(
            navController = nav,
            startDestination = startRoute,
            modifier = Modifier.padding(padding),
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None }
        ) {
            composable(Routes.Onboarding) {
                ScanScreen(onIdentity = saveIdentity, onManual = { nav.navigate(Routes.OnboardingManual) })
            }
            composable(Routes.OnboardingManual) {
                ManualScreen(onBack = back, onIdentity = saveIdentity)
            }
            composable(Routes.OnboardingConfirm) {
                (justSaved ?: (identityState as? IdentityState.Present)?.identity)?.let { identity ->
                    ConfirmScreen(
                        identity = identity,
                        onDone = {
                            // Clear everything (also the "re-scan from Setup" case) so Feed is the only screen.
                            nav.navigate(Routes.Feed) { popUpTo(nav.graph.id) { inclusive = true } }
                        }
                    )
                }
            }
            composable(Routes.Feed) { FeedPlaceholder(nav) }
            composable(Routes.Beacon) { Placeholder("Beacon", "M.10") }
            composable(Routes.Setup) {
                // Temporary: shows the stored identity and the re-scan path until the real Setup (M.12).
                Placeholder("Setup", "M.12") {
                    (identityState as? IdentityState.Present)?.identity?.let { identity ->
                        SectionLabel("Call sign")
                        Text(identity.callSign, style = SaferType.BodyLarge)
                        identity.displayName?.let { Text(it, style = SaferType.Body) }
                        identity.teamType?.let { Text("$it team", style = SaferType.Body) }
                    }
                    SecondaryButton("RE-SCAN CARD", onClick = { nav.navigate(Routes.Onboarding) })
                }
            }
            composable(Routes.Find) { Placeholder("Find", "M.12", onBack = back) }
            composable(Routes.QuickMessage) {
                Placeholder("Quick message", "M.8", onBack = back) {
                    PrimaryButton("SEND", onClick = { nav.navigate(Routes.Sending) })
                }
            }
            composable(Routes.ReportType) {
                Placeholder("New report · 1 of 2", "M.9", onBack = back) {
                    PrimaryButton("NEXT", onClick = { nav.navigate(Routes.ReportDescribe) })
                }
            }
            composable(Routes.ReportDescribe) {
                Placeholder("New report · 2 of 2", "M.9", onBack = back) {
                    PrimaryButton("SEND REPORT", onClick = { nav.navigate(Routes.Sending) })
                }
            }
            composable(Routes.Sending) {
                Placeholder("Sending…", "M.8") {
                    PrimaryButton("DONE", onClick = { nav.popBackStack(Routes.Feed, inclusive = false) })
                }
            }
            composable(Routes.ReportDetail) { e ->
                Placeholder("Report detail", "M.6", onBack = back) {
                    Text("id = ${e.arguments?.getString("id")}", style = SaferType.Body)
                }
            }
            composable(Routes.SentMessage) { e ->
                Placeholder("Your message", "M.11", onBack = back) {
                    Text("id = ${e.arguments?.getString("id")}", style = SaferType.Body)
                }
            }
        }
    }
}

/** App bar, a "built in M.x" note and optional extras. Replaced screen by screen. */
@Composable
private fun Placeholder(
    title: String,
    builtIn: String,
    onBack: (() -> Unit)? = null,
    extras: @Composable ColumnScope.() -> Unit = {}
) {
    // Every screen paints its own opaque background. Navigation keeps the previous screen
    // composed for a moment after a switch, and a transparent screen would show it through.
    Column(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        AppBar(title = title, onBack = onBack)
        HorizontalDivider(color = SaferColors.Hairline)
        Column(
            modifier = Modifier.padding(SaferDimens.Gutter),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionLabel("Placeholder")
            Text("Built in Phase $builtIn", style = SaferType.Body)
            extras()
        }
    }
}

/**
 * Feed placeholder: the real top bar, status strip and docked action bar, with the M.1 radio
 * check in the middle so the app keeps listening and showing received packets until M.6.
 */
@Composable
private fun FeedPlaceholder(nav: NavHostController) {
    Column(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        AppBar(title = "Channel", actionLabel = "FIND", onAction = { nav.navigate(Routes.Find) })
        StatusStrip(left = "CABLE · LISTENING", right = "BEACON OFF")
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(SaferColors.White)
                .verticalScroll(rememberScrollState())
                .padding(SaferDimens.Gutter),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RadioCheckPanel()
            SectionLabel("Dev links (removed in M.6)")
            Row {
                TextAction("DETAIL", onClick = { nav.navigate(Routes.reportDetail("demo")) })
                TextAction("SENT", onClick = { nav.navigate(Routes.sentMessage("demo")) })
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SaferColors.Screen)
                .padding(horizontal = SaferDimens.Gutter, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PrimaryButton(
                "QUICK MESSAGE",
                onClick = { nav.navigate(Routes.QuickMessage) },
                modifier = Modifier.weight(1f)
            )
            SecondaryButton(
                "REPORT",
                onClick = { nav.navigate(Routes.ReportType) },
                modifier = Modifier.widthIn(min = 100.dp)
            )
        }
    }
}
