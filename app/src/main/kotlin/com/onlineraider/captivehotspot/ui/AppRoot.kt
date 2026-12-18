package com.onlineraider.captivehotspot.ui

import com.onlineraider.captivehotspot.Strings
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import com.onlineraider.captivehotspot.ui.components.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.onlineraider.captivehotspot.ui.screens.AccountsScreen
import com.onlineraider.captivehotspot.ui.screens.DevicesScreen
import com.onlineraider.captivehotspot.ui.screens.LimitsScreen
import com.onlineraider.captivehotspot.ui.screens.PortalDesignScreen
import com.onlineraider.captivehotspot.ui.screens.PreviewScreen
import com.onlineraider.captivehotspot.ui.screens.SettingsScreen
import com.onlineraider.captivehotspot.ui.screens.StartScreen
import com.onlineraider.captivehotspot.ui.screens.VpnScreen
import com.onlineraider.captivehotspot.ui.screens.WebActivityScreen
import com.onlineraider.captivehotspot.ui.screens.WebFilterScreen

enum class Screen(val title: String) {
    Start("Captive Portal"),
    Devices("Verbundene Geräte"),
    Design("Portal-Design"),
    Settings("Einstellungen"),
    Accounts("Zugang & Konten"),
    Limits("Limits"),
    WebFilter("Web-Filter"),
    WebActivity("Web-Aktivität"),
    Vpn("VPN-Weiterleitung"),
    Hotspot("Hotspot"),
    Update("Updates"),
    Vouchers("Vouchers"),
    Preview("Vorschau"),
}

private data class Tab(val screen: Screen, val label: String, val selected: ImageVector, val unselected: ImageVector)

private val tabs = listOf(
    Tab(Screen.Start, "Start", Icons.Rounded.Home, Icons.Outlined.Home),
    Tab(Screen.Devices, "Geräte", Icons.Rounded.Devices, Icons.Outlined.Devices),
    Tab(Screen.Design, "Design", Icons.Rounded.Palette, Icons.Outlined.Palette),
    Tab(Screen.Settings, "Mehr", Icons.Rounded.Settings, Icons.Outlined.Settings),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalAnimationApi::class)
@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    val context = LocalContext.current
    val stack = remember { mutableStateListOf(Screen.Start) }
    val current = stack.last()
    val snackbar = remember { SnackbarHostState() }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    var previewError by remember { mutableStateOf<String?>(null) }

    fun goTab(s: Screen) {
        if (s == current) return
        stack.clear()
        stack.add(Screen.Start)
        if (s != Screen.Start) stack.add(s)
    }
    fun push(s: Screen) { stack.add(s) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    BackHandler(enabled = stack.size > 1) { pop() }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    // Release the preview server when leaving the preview screen.
    DisposableEffect(current) {
        onDispose { if (current == Screen.Preview) vm.stopPreview() }
    }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.togglePortal()
    }
    val onToggle = {
        val needs = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needs && !vm.portal.value.running) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.togglePortal()
    }

    val selectedTab = when (current) {
        Screen.Start -> Screen.Start
        Screen.Devices -> Screen.Devices
        Screen.Design, Screen.Preview -> Screen.Design
        Screen.Settings, Screen.Accounts, Screen.Limits, Screen.WebFilter, Screen.WebActivity, Screen.Vpn, Screen.Hotspot, Screen.Update, Screen.Vouchers -> Screen.Settings
    }
    val showNav = current == Screen.Start || current == Screen.Devices || current == Screen.Design || current == Screen.Settings

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text(current.title, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    if (!showNav) {
                        IconButton(onClick = { pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, Strings.tr("Zurück")) }
                    }
                },
                scrollBehavior = scroll,
            )
        },
        bottomBar = {
            if (showNav) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { t ->
                        val sel = t.screen == selectedTab
                        NavigationBarItem(
                            selected = sel,
                            onClick = { goTab(t.screen) },
                            icon = { Icon(if (sel) t.selected else t.unselected, null) },
                            label = { Text(t.label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        AnimatedContent(
            targetState = current,
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            modifier = Modifier.padding(inner),
            label = "screens",
        ) { screen ->
            Box {
                when (screen) {
                    Screen.Start -> StartScreen(vm, onToggle = onToggle, onOpenDevices = { goTab(Screen.Devices) })
                    Screen.Devices -> DevicesScreen(vm)
                    Screen.Design -> PortalDesignScreen(vm, onPreview = { draft ->
                        previewError = vm.startPreview(draft)
                        push(Screen.Preview)
                    })
                    Screen.Settings -> SettingsScreen(vm, onOpenAccounts = { push(Screen.Accounts) }, onOpenLimits = { push(Screen.Limits) }, onOpenWebFilter = { push(Screen.WebFilter) }, onOpenVpn = { push(Screen.Vpn) }, onOpenHotspot = { push(Screen.Hotspot) }, onOpenUpdate = { push(Screen.Update) }, onOpenVouchers = { push(Screen.Vouchers) })
                    Screen.Accounts -> AccountsScreen(vm)
                    Screen.Limits -> LimitsScreen(vm)
                    Screen.WebFilter -> WebFilterScreen(vm, onOpenActivity = { push(Screen.WebActivity) })
                    Screen.Vpn -> VpnScreen(vm)
                    Screen.Vouchers -> com.onlineraider.captivehotspot.ui.screens.VouchersScreen(vm)
                    Screen.Update -> com.onlineraider.captivehotspot.ui.screens.UpdateScreen(vm)
                    Screen.Hotspot -> com.onlineraider.captivehotspot.ui.screens.HotspotScreen(vm)
                    Screen.WebActivity -> WebActivityScreen(vm, onOpenFilter = { push(Screen.WebFilter) })
                    Screen.Preview -> PreviewScreen(previewError)
                }
            }
        }
    }
}
