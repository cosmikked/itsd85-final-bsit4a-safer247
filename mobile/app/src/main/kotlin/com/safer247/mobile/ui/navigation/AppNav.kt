package com.safer247.mobile.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.safer247.mobile.identity.Identity
import com.safer247.mobile.radio.RadioRepository
import com.safer247.mobile.identity.IdentityRepository
import com.safer247.mobile.identity.IdentityState
import com.safer247.mobile.data.DispatchStateStore
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.ui.beacon.BeaconScreen
import com.safer247.mobile.ui.feed.FeedScreen
import com.safer247.mobile.ui.find.FindFilter
import com.safer247.mobile.ui.find.FindScreen
import com.safer247.mobile.ui.message.QuickMessageScreen
import com.safer247.mobile.ui.message.SentMessageScreen
import com.safer247.mobile.ui.onboarding.ConfirmScreen
import com.safer247.mobile.ui.onboarding.ManualScreen
import com.safer247.mobile.ui.onboarding.ScanScreen
import com.safer247.mobile.radio.ReportDraft
import com.safer247.mobile.ui.report.ReportDescribeScreen
import com.safer247.mobile.ui.report.ReportDetailScreen
import com.safer247.mobile.ui.report.ReportTypeScreen
import com.safer247.mobile.ui.setup.SetupScreen
import kotlinx.coroutines.launch
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.BottomNav
import com.safer247.mobile.ui.components.BottomNavItem
import com.safer247.mobile.ui.components.SaferIcons
import com.safer247.mobile.ui.components.SectionLabel
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

private val bottomItems = listOf(
    BottomNavItem("FEED", Routes.Feed, SaferIcons.Feed),
    BottomNavItem("BEACON", Routes.Beacon, SaferIcons.Beacon),
    BottomNavItem("SETUP", Routes.Setup, SaferIcons.Setup)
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
    val store = remember { MessageStore(context) }
    val dispatchState = remember { DispatchStateStore(context) }
    // A send that was cut off by the app being killed never recorded its result; mark it failed.
    LaunchedEffect(Unit) {
        if (!RadioRepository.isTransmitting.value) store.failUnfinishedSends()
    }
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
    AppNavHost(repo = repo, store = store, dispatchState = dispatchState, identityState = identityState, startRoute = start)
}

@Composable
private fun AppNavHost(
    repo: IdentityRepository,
    store: MessageStore,
    dispatchState: DispatchStateStore,
    identityState: IdentityState,
    startRoute: String
) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val back: () -> Unit = { nav.popBackStack() }

    // The report being written, kept here so BACK from step 2 keeps it and a rotation does not lose it.
    // Cleared whenever a new report is started and after one is sent.
    var reportChoice by rememberSaveable { mutableStateOf("") }
    var reportOtherName by rememberSaveable { mutableStateOf("") }
    var reportText by rememberSaveable { mutableStateOf("") }
    var reportId by rememberSaveable { mutableStateOf("") }
    val clearReportDraft: () -> Unit = {
        reportChoice = ""
        reportOtherName = ""
        reportText = ""
        reportId = ""
    }

    // A tapped notification asks to open the Feed or one report. Wait until the graph is up, skip it while
    // onboarding (nothing to open yet), and carry it out once.
    val openRequest by OpenRequest.target.collectAsState()
    LaunchedEffect(openRequest, route) {
        val target = openRequest ?: return@LaunchedEffect
        val current = route ?: return@LaunchedEffect
        if (!current.startsWith("onboarding")) {
            nav.popBackStack(Routes.Feed, inclusive = false)
            if (target is OpenRequest.Target.Report) nav.navigate(Routes.reportDetail(target.messageId.toString()))
        }
        OpenRequest.consume()
    }

    // What Find is asking for. Kept here so it survives opening a message and rotating the phone; it is not
    // saved to disk, so a restarted app shows everything again.
    var findFilter by rememberSaveable(stateSaver = FindFilter.Saver) { mutableStateOf(FindFilter()) }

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
                ScanScreen(
                    onIdentity = saveIdentity,
                    onManual = { nav.navigate(Routes.OnboardingManual) },
                    // Only a re-scan from Setup can be cancelled; a first launch has nothing to go back to.
                    onCancel = if (nav.previousBackStackEntry != null) back else null
                )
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
            composable(Routes.Feed) {
                FeedScreen(
                    store = store,
                    callSign = (identityState as? IdentityState.Present)?.identity?.callSign,
                    dispatchState = dispatchState,
                    onFind = { nav.navigate(Routes.Find) },
                    onOpenReport = { id -> nav.navigate(Routes.reportDetail(id.toString())) },
                    onOpenSent = { id -> nav.navigate(Routes.sentMessage(id.toString())) },
                    filter = findFilter,
                    onClearFilter = { findFilter = FindFilter() },
                    onQuickMessage = { nav.navigate(Routes.QuickMessage) },
                    onNewReport = {
                        clearReportDraft()
                        nav.navigate(Routes.ReportType)
                    }
                )
            }
            composable(Routes.Beacon) {
                val callSign = (identityState as? IdentityState.Present)?.identity?.callSign
                if (callSign != null) BeaconScreen(callSign = callSign)
            }
            composable(Routes.Setup) {
                SetupScreen(
                    identity = (identityState as? IdentityState.Present)?.identity,
                    onRescan = { nav.navigate(Routes.Onboarding) }
                )
            }
            composable(Routes.Find) {
                FindScreen(
                    store = store,
                    current = findFilter,
                    onApply = {
                        findFilter = it
                        nav.popBackStack()
                    },
                    onBack = back
                )
            }
            composable(Routes.QuickMessage) {
                val callSign = (identityState as? IdentityState.Present)?.identity?.callSign
                if (callSign == null) {
                    LaunchedEffect(Unit) { nav.popBackStack() }
                } else {
                    QuickMessageScreen(
                        callSign = callSign,
                        store = store,
                        onBack = back,
                        // The Feed shows the message going out; no separate Sending screen.
                        onSent = { nav.popBackStack(Routes.Feed, inclusive = false) }
                    )
                }
            }
            composable(Routes.ReportType) {
                ReportTypeScreen(
                    choice = reportChoice,
                    otherName = reportOtherName,
                    onChoice = { reportChoice = it },
                    onOtherName = { reportOtherName = it },
                    onNext = {
                        // The ID is made once, so BACK and NEXT again keep the same one.
                        if (reportId.isEmpty()) reportId = ReportDraft.newReportId()
                        nav.navigate(Routes.ReportDescribe)
                    },
                    onBack = back
                )
            }
            composable(Routes.ReportDescribe) {
                val callSign = (identityState as? IdentityState.Present)?.identity?.callSign
                val typeName = ReportDraft.resolveTypeName(reportChoice, reportOtherName)
                if (callSign == null || typeName == null || reportId.isEmpty()) {
                    // Nothing valid to describe (for example the app was restarted): start over.
                    LaunchedEffect(Unit) { nav.popBackStack(Routes.Feed, inclusive = false) }
                } else {
                    ReportDescribeScreen(
                        callSign = callSign,
                        typeName = typeName,
                        reportId = reportId,
                        description = reportText,
                        onDescription = { reportText = it },
                        store = store,
                        onBack = back,
                        // The Feed shows the report going out; no separate Sending screen.
                        onSent = {
                            clearReportDraft()
                            nav.popBackStack(Routes.Feed, inclusive = false)
                        }
                    )
                }
            }
            composable(Routes.ReportDetail) { e ->
                val id = e.arguments?.getString("id")?.toLongOrNull()
                if (id == null) {
                    LaunchedEffect(Unit) { nav.popBackStack() }
                } else {
                    ReportDetailScreen(
                        store = store,
                        id = id,
                        onBack = back,
                        // Until Quick Message exists (M.8) this opens its placeholder.
                        onReply = { nav.navigate(Routes.QuickMessage) }
                    )
                }
            }
            composable(Routes.SentMessage) { e ->
                val id = e.arguments?.getString("id")?.toLongOrNull()
                if (id == null) {
                    LaunchedEffect(Unit) { nav.popBackStack() }
                } else {
                    SentMessageScreen(store = store, id = id, onBack = back)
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
