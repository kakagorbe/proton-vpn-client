package com.example.protonvpn

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.protonvpn.BuildConfig
import com.example.protonvpn.model.ManualServer
import com.example.protonvpn.model.ProtonServer
import com.example.protonvpn.ui.AccountInfo
import com.example.protonvpn.ui.ProtonUiState
import com.example.protonvpn.ui.ProtonViewModel
import com.example.protonvpn.ui.WebLoginScreen
import com.example.protonvpn.api.WebViewApiTransport
import com.example.protonvpn.ui.theme.ProtonTheme
import com.example.protonvpn.vpn.VpnState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 1.0.11: hidden WebView API transport (last resort when OkHttp
        // cannot reach Proton): its 1x1 invisible WebView lives on this
        // activity's content view. Attaching is idempotent — rotation
        // re-attaches the same view.
        WebViewApiTransport.attach(this)
        setContent {
            val vm: ProtonViewModel = viewModel(factory = ProtonViewModel.Factory(application))
            var showAbout by rememberSaveable { mutableStateOf(false) }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ProtonTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        // Soft fade + slight slide when opening / closing About.
                        AnimatedContent(
                            targetState = showAbout,
                            transitionSpec = {
                                (fadeIn(animationSpec = tween(300, easing = FastOutSlowInEasing)) +
                                    slideInVertically(
                                        initialOffsetY = { it / 16 },
                                        animationSpec = tween(300, easing = FastOutSlowInEasing)
                                    )) togetherWith
                                    (fadeOut(animationSpec = tween(200)) +
                                        slideOutVertically(
                                            targetOffsetY = { -it / 16 },
                                            animationSpec = tween(200)
                                        ))
                            },
                            label = "aboutSwitch"
                        ) { about ->
                            if (about) {
                                AboutScreen(onBack = { showAbout = false })
                            } else {
                                ProtonScreen(vm = vm, onOpenAbout = { showAbout = true })
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class Tab { Connection, Servers, Accounts }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtonScreen(vm: ProtonViewModel, onOpenAbout: () -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.Connection) }
    var pendingConnect by remember { mutableStateOf(false) }
    var showPasteDialog by rememberSaveable { mutableStateOf(false) }
    var pasteText by rememberSaveable { mutableStateOf("") }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var showWebLogin by rememberSaveable { mutableStateOf(false) }

    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            vm.startConnectService()
        } else {
            vm.setStatus("مجوز VPN رد شد")
        }
    }

    fun doConnect() {
        vm.prepareAndConnect { intent -> vpnLauncher.launch(intent) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        if (pendingConnect) {
            pendingConnect = false
            doConnect()
        }
    }

    val confPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) vm.importWgConfigUri(uri)
    }

    fun onConnectTapped() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingConnect = true
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            doConnect()
        }
    }

    // In-app browser login takes over the whole screen while open.
    if (showWebLogin) {
        WebLoginScreen(vm = vm, onClose = { showWebLogin = false })
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == Tab.Connection,
                    onClick = { tab = Tab.Connection },
                    icon = { Icon(Icons.Default.PowerSettingsNew, contentDescription = null) },
                    label = { Text("اتصال") }
                )
                NavigationBarItem(
                    selected = tab == Tab.Servers,
                    onClick = { tab = Tab.Servers },
                    icon = { Icon(Icons.Default.Public, contentDescription = null) },
                    label = { Text("سرورها") }
                )
                NavigationBarItem(
                    selected = tab == Tab.Accounts,
                    onClick = { tab = Tab.Accounts },
                    icon = { Icon(Icons.Default.AccountCircle, contentDescription = null) },
                    label = { Text("اکانت") }
                )
            }
        }
    ) { padding ->
        // Soft fade + slight slide when switching between Servers and Accounts.
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                (fadeIn(animationSpec = tween(300, easing = FastOutSlowInEasing)) +
                    slideInVertically(
                        initialOffsetY = { it / 12 },
                        animationSpec = tween(300, easing = FastOutSlowInEasing)
                    )) togetherWith
                    (fadeOut(animationSpec = tween(200)) +
                        slideOutVertically(
                            targetOffsetY = { -it / 12 },
                            animationSpec = tween(200)
                        ))
            },
            label = "tabSwitch",
            modifier = Modifier.padding(padding)
        ) { currentTab ->
            when (currentTab) {
                Tab.Connection -> ConnectionTab(
                    vm = vm,
                    state = state,
                    onConnectTapped = ::onConnectTapped,
                    onOpenAbout = onOpenAbout
                )
                Tab.Servers -> ServersTab(
                    vm = vm,
                    state = state,
                    padding = PaddingValues(0.dp),
                    showHelp = showHelp,
                    onToggleHelp = { showHelp = !showHelp },
                    onPickFile = { confPicker.launch(arrayOf("*/*")) },
                    onPaste = { showPasteDialog = true }
                )
                Tab.Accounts -> AccountsTab(
                    vm = vm,
                    state = state,
                    padding = PaddingValues(0.dp),
                    onOpenWebLogin = { showWebLogin = true }
                )
            }
        }
    }

    if (showPasteDialog) {
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            title = { Text("چسباندن متن کانفیگ") },
            text = {
                OutlinedTextField(
                    value = pasteText,
                    onValueChange = { pasteText = it },
                    label = { Text("متن کامل فایل .conf") },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.importWgConfigText(pasteText, "wireguard.conf")
                    pasteText = ""
                    showPasteDialog = false
                }) { Text("ذخیره کانفیگ") }
            },
            dismissButton = {
                TextButton(onClick = { showPasteDialog = false }) { Text("انصراف") }
            }
        )
    }
}

// ---------------------------------------------------------------------
// Connection tab — brand head + hero with the rotating-arcs connect
// button (circle sample 4 «قوس‌های چرخان») + stat chips.
// ---------------------------------------------------------------------

@Composable
private fun ConnectionTab(
    vm: ProtonViewModel,
    state: ProtonUiState,
    onConnectTapped: () -> Unit,
    onOpenAbout: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(modifier = Modifier.height(4.dp))
        AppHeadRow(onOpenAbout = onOpenAbout)
        LuxuryHero(
            state = state,
            onConnectTapped = onConnectTapped,
            onDisconnect = { vm.disconnect() }
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

// ---------------------------------------------------------------------
// Servers tab — account servers + manual servers. The connect hero
// lives on the Connection tab now.
// ---------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServersTab(
    vm: ProtonViewModel,
    state: ProtonUiState,
    padding: PaddingValues,
    showHelp: Boolean,
    onToggleHelp: () -> Unit,
    onPickFile: () -> Unit,
    onPaste: () -> Unit
) {
    var showAddManualDialog by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(modifier = Modifier.height(4.dp)) }

        // ---- Sub-section (a): account servers ----
        item {
            Text(
                "سرورهای اکانت",
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF9A8FC7)
            )
        }

        // ---- Servers header: count + update button + ping ----
        item {
            ServersHeaderCard(
                state = state,
                onRefresh = { vm.fetchServers(force = true) },
                onPing = { vm.measurePings() }
            )
        }

        // ---- Search + auto/manual ----
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { vm.setSearchQuery(it) },
                label = { Text("جستجوی کشور یا سرور (NL, US, JP…)") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { vm.setSearchQuery("") }) {
                            Icon(Icons.Default.Close, contentDescription = "پاک کردن")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (state.autoSelect) "حالت خودکار (بهترین پینگ)" else "حالت انتخاب دستی",
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (state.autoSelect) "خودکار بهترین سرور را انتخاب می‌کند" else "خودت از لیست انتخاب کن",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.autoSelect,
                    onCheckedChange = { vm.toggleAutoSelect(it) }
                )
            }
        }

        // ---- API auth-required banner ----
        if (state.apiAuthRequired) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("پروتون بدون ورود لیست نمی‌دهد", fontWeight = FontWeight.Bold)
                            Text(
                                state.serversError ?: "",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        TextButton(onClick = { vm.fetchServers(force = true) }) { Text("تلاش دوباره") }
                    }
                }
            }
        }

        // ---- Loading / empty / error / list ----
        if (state.isLoadingServers && state.servers.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("در حال دریافت لیست سرورها از پروتون…")
                    }
                }
            }
        } else if (state.servers.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(20.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("لیست سرور خالی است", fontWeight = FontWeight.Bold)
                        Text(
                            state.serversError ?: "اینترنت را چک کن و دوباره تلاش کن",
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(onClick = { vm.fetchServers(force = true) }) { Text("تلاش دوباره") }
                    }
                }
            }
        } else if (state.filteredServers.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "برای «${state.searchQuery}» چیزی پیدا نشد",
                        modifier = Modifier.padding(20.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            items(state.filteredServers, key = { it.id }) { srv ->
                ServerRow(
                    modifier = Modifier.animateItemPlacement(),
                    server = srv,
                    isSelected = state.selectedServerId == srv.id,
                    onClick = { vm.selectServer(srv.id, manual = true) }
                )
            }
        }

        // ---- Manual servers (user-added WireGuard peers) ----
        item {
            ManualServersSection(
                state = state,
                onAdd = { showAddManualDialog = true },
                onSelect = { vm.selectManualServer(it) },
                onDelete = { vm.removeManualServer(it) }
            )
        }

        // ---- Manual .conf — small optional fallback, not the main flow ----
        item {
            WgConfigCard(
                state = state,
                showHelp = showHelp,
                onToggleHelp = onToggleHelp,
                onPickFile = onPickFile,
                onPaste = onPaste,
                onRemove = { vm.removeWgConfig() }
            )
        }

        // ---- About the creator (footer) ----
        item {
            Text(
                "این برنامه بدون ورود به اکانت پروتون، لیست سرور را نمی‌گیرد؛ " +
                    "پروتون لیست رایگان را فقط به کاربران واردشده می‌دهد.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showAddManualDialog) {
        AddManualServerDialog(
            onDismiss = { showAddManualDialog = false },
            onConfirm = { name, endpoint, publicKey, presharedKey ->
                vm.addManualServer(name, endpoint, publicKey, presharedKey)
            }
        )
    }
}

// ---------------------------------------------------------------------
// Servers tab hero — sample 3 "پروتون تیره لوکس": brand head, centred
// status, big circular connect button with a purple glow, stat chips.
// ---------------------------------------------------------------------

@Composable
private fun AppHeadRow(onOpenAbout: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.Shield,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.width(7.dp))
        Column {
            Text("Proton VPN", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Text(
                "فقط پروتون • سرورهای رایگان",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        IconButton(onClick = onOpenAbout) {
            Icon(Icons.Default.Info, contentDescription = "درباره برنامه")
        }
    }
}

@Composable
private fun LuxuryHero(
    state: ProtonUiState,
    onConnectTapped: () -> Unit,
    onDisconnect: () -> Unit
) {
    val connection = state.connectionState
    val connected = connection is VpnState.Connected
    val connecting = connection is VpnState.Connecting
    val failed = connection is VpnState.Failed

    val (title, subtitle) = when (val c = connection) {
        is VpnState.Connected -> "متصل" to
            "متصل به ${c.label} • از ${
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(c.sinceMs))
            }"
        VpnState.Connecting -> "در حال اتصال…" to "در حال برقراری تونل WireGuard"
        is VpnState.Failed -> "خطا در اتصال" to c.message
        VpnState.Disconnected -> "قطع است" to
            "تونل VPN برقرار نیست؛ اینترنت تو از VPN رد نمی‌شود"
    }

    // Live connection timer (UI only): ticks once a second while connected.
    val sinceMs = (connection as? VpnState.Connected)?.sinceMs ?: 0L
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connected) {
        if (connected) {
            while (true) {
                delay(1000)
                nowMs = System.currentTimeMillis()
            }
        }
    }
    val timerText = if (connected) formatElapsed(nowMs - sinceMs) else "—"

    // Colours glide when the connection state changes.
    val buttonFill by animateColorAsState(
        targetValue = if (connected) Color(0xFF0F2C22) else Color(0xFF171231),
        animationSpec = tween(400),
        label = "luxuryButtonFill"
    )
    val buttonBorder by animateColorAsState(
        targetValue = if (connected) Color(0xFF1FD68F) else Color(0xFF6D4AFF),
        animationSpec = tween(400),
        label = "luxuryButtonBorder"
    )
    val buttonTextColor by animateColorAsState(
        targetValue = if (connected) Color(0xFF7DF0C2) else Color(0xFFC9BAFF),
        animationSpec = tween(400),
        label = "luxuryButtonText"
    )
    val glowColor = if (connected) Color(0xFF1FD68F) else Color(0xFF6D4AFF)
    val glowAlpha by animateFloatAsState(
        targetValue = if (connected) 0.95f else 0.35f,
        animationSpec = tween(600),
        label = "heroGlow"
    )
    val density = LocalDensity.current
    val glowRadius = with(density) { 125.dp.toPx() }

    // Pulsing ring while the tunnel is connecting (alpha + scale only —
    // cheap, same pattern as the old status icon).
    val pulse = rememberInfiniteTransition(label = "connectPulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseScale"
    )
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.7f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseAlpha"
    )

    // Circle sample 4 «قوس‌های چرخان»: two dashed arcs rotating in
    // opposite directions around the button — purple when
    // disconnected, green when connected.
    val arcs = rememberInfiniteTransition(label = "rotatingArcs")
    val arcCw by arcs.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(6000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "arcCw"
    )
    val arcCcw by arcs.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "arcCcw"
    )
    val arcColor = if (connected) Color(0xFF1FD68F) else Color(0xFFA78BFF)

    val buttonLabel = when {
        connected -> "قطع اتصال"
        connecting || state.isPreparingConnection -> "در حال اتصال"
        else -> "اتصال"
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // ---- Status line + subtitle (centred, like the sample) ----
        AnimatedContent(
            targetState = title to subtitle,
            transitionSpec = {
                (fadeIn(animationSpec = tween(300, easing = FastOutSlowInEasing)) +
                    slideInVertically(
                        initialOffsetY = { it / 8 },
                        animationSpec = tween(300, easing = FastOutSlowInEasing)
                    )) togetherWith
                    (fadeOut(animationSpec = tween(200)) +
                        slideOutVertically(
                            targetOffsetY = { -it / 8 },
                            animationSpec = tween(200)
                        ))
            },
            label = "statusText"
        ) { (animatedTitle, animatedSubtitle) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(connected = connected, connecting = connecting, failed = failed)
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(animatedTitle, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                }
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    animatedSubtitle,
                    fontSize = 11.5.sp,
                    color = Color(0xFF9A8FC7),
                    textAlign = TextAlign.Center
                )
            }
        }
        if (state.wasConnectedBeforeRestart && !connected && !connecting) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "دفعه قبل وصل بودی ولی برنامه بسته شد؛ برای اتصال دوباره دکمه را بزن",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
        }
        if (state.statusMessage.isNotBlank() && state.statusMessage != "آماده") {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                state.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ---- Purple glow + big circular connect button (sample 3) ----
        Box(
            modifier = Modifier.size(250.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                glowColor.copy(alpha = 0.5f * glowAlpha),
                                Color.Transparent
                            ),
                            radius = glowRadius
                        )
                    )
            )
            // ---- Rotating dashed arcs (circle sample 4) ----
            Canvas(modifier = Modifier.fillMaxSize()) {
                val outerStroke = Stroke(
                    width = 3.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(26f, 18f), 0f)
                )
                val innerStroke = Stroke(
                    width = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 16f), 0f)
                )
                rotate(arcCw) {
                    drawArc(
                        color = arcColor,
                        startAngle = -90f,
                        sweepAngle = 250f,
                        useCenter = false,
                        style = outerStroke,
                        size = Size(size.width, size.height)
                    )
                }
                rotate(arcCcw) {
                    val inset = 18.dp.toPx()
                    drawArc(
                        color = arcColor.copy(alpha = 0.45f),
                        startAngle = -90f,
                        sweepAngle = 210f,
                        useCenter = false,
                        style = innerStroke,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2, size.height - inset * 2)
                    )
                }
            }
            if (connecting) {
                Box(
                    modifier = Modifier
                        .size(142.dp)
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                            alpha = pulseAlpha
                        }
                        .border(2.dp, buttonBorder, CircleShape)
                )
            }
            Box(
                modifier = Modifier
                    .size(142.dp)
                    .shadow(
                        elevation = 34.dp,
                        shape = CircleShape,
                        ambientColor = glowColor.copy(alpha = 0.45f),
                        spotColor = glowColor.copy(alpha = 0.45f)
                    )
                    .clip(CircleShape)
                    .background(buttonFill)
                    .border(1.5.dp, buttonBorder, CircleShape)
                    .clickable(
                        enabled = !connecting && !state.isPreparingConnection
                    ) { if (connected) onDisconnect() else onConnectTapped() },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        tint = buttonTextColor,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    AnimatedContent(
                        targetState = buttonLabel,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(250)) togetherWith
                                fadeOut(animationSpec = tween(200))
                        },
                        label = "connectButtonLabel"
                    ) { label ->
                        Text(
                            label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = buttonTextColor,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // ---- Stat chips: time / ping / down / up (sample 3) ----
        StatChips(state = state, timerText = timerText)

        if (!connected && !connecting) {
            Spacer(modifier = Modifier.height(8.dp))
            val manualName = state.selectedManualServer?.name
            Text(
                text = when {
                    manualName != null -> "با زدن دکمه، به سرور دستی «$manualName» وصل می‌شوی"
                    !state.isLoggedIn -> "برای اتصال اول از تب «اکانت» وارد شو"
                    !state.hasWgConfig -> "با زدن دکمه، کانفیگ خودکار ساخته می‌شود"
                    state.selectedServer == null -> "اول یک سرور از لیست انتخاب کن"
                    else -> "با زدن دکمه، تونل واقعی WireGuard ساخته می‌شود"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Status dot (sample 3): green + halo when connected, blinking amber while connecting. */
@Composable
private fun StatusDot(connected: Boolean, connecting: Boolean, failed: Boolean) {
    val dotColor = when {
        connected -> Color(0xFF1FD68F)
        connecting -> Color(0xFFF5A623)
        failed -> MaterialTheme.colorScheme.error
        else -> Color(0xFFB6B3C9)
    }
    val blink = rememberInfiniteTransition(label = "dotBlink")
    val blinkAlpha by blink.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dotBlinkAlpha"
    )
    Box(contentAlignment = Alignment.Center) {
        if (connected) {
            Box(
                modifier = Modifier
                    .size(17.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = 0.18f))
            )
        }
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(dotColor)
                .graphicsLayer { alpha = if (connecting) blinkAlpha else 1f }
        )
    }
}

/** The four pill chips under the connect button (sample 3). */
@Composable
private fun StatChips(state: ProtonUiState, timerText: String) {
    val connected = state.connectionState is VpnState.Connected
    val pingText = state.selectedServer?.pingMs?.let { "$it ms" } ?: "—"
    val chips = listOf(
        "زمان" to if (connected) timerText else "—",
        "پینگ" to pingText,
        "↓" to if (connected) formatSpeed(state.rxBps) else "—",
        "↑" to if (connected) formatSpeed(state.txBps) else "—"
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center
    ) {
        chips.forEachIndexed { index, (label, value) ->
            if (index > 0) Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(
                        1.dp,
                        Color(0xFFA78BFF).copy(alpha = 0.28f),
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 13.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, fontSize = 11.sp, color = Color(0xFFCBBFFB))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        value,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

private fun formatElapsed(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun formatSpeed(bytesPerSecond: Long): String {
    return when {
        bytesPerSecond < 1024 -> "$bytesPerSecond B/s"
        bytesPerSecond < 1024 * 1024 ->
            String.format(Locale.US, "%.1f KB/s", bytesPerSecond / 1024.0)
        else ->
            String.format(Locale.US, "%.1f MB/s", bytesPerSecond / 1024.0 / 1024.0)
    }
}

/** "NL" -> 🇳🇱 (regional indicator symbols). */
private fun flagEmoji(countryCode: String): String {
    val code = countryCode.trim().uppercase(Locale.US)
    if (code.length != 2 || code.any { it !in 'A'..'Z' }) return "🏳️"
    val base = 0x1F1E6
    val chars = code.flatMap { ch -> Character.toChars(base + (ch - 'A')).toList() }.toCharArray()
    return String(chars)
}

@Composable
fun WgConfigCard(
    state: ProtonUiState,
    showHelp: Boolean,
    onToggleHelp: () -> Unit,
    onPickFile: () -> Unit,
    onPaste: () -> Unit,
    onRemove: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VpnKey, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text("کانفیگ دستی (اختیاری)", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onToggleHelp) {
                    Icon(Icons.Default.HelpOutline, contentDescription = "راهنما")
                }
            }
            Text(
                "معمولاً لازم نیست: بعد از ورود، کانفیگ خودکار ساخته می‌شود. این بخش فقط برای وقتی است که کانفیگ خودکار کار نکرد.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (showHelp) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "کانفیگ را از کجا بگیرم؟\n" +
                        "۱) وارد account.protonvpn.com شو\n" +
                        "۲) برو به Downloads ← WireGuard configuration\n" +
                        "۳) یک سرور انتخاب کن و فایل .conf را دانلود کن\n" +
                        "۴) همان فایل را اینجا وارد کن\n" +
                        "کلید و کانفیگت را برای هیچ‌کس نفرست؛ فقط همین‌جا واردش کن.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.hasWgConfig) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF8BD9A4))
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(state.wgConfigName ?: "wireguard.conf", fontWeight = FontWeight.Medium)
                        Text(
                            "سرور: ${state.wgEndpoint ?: "—"} • ذخیره امن (رمزگذاری‌شده)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onRemove) {
                        Icon(Icons.Default.Delete, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("حذف")
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPickFile, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.FileUpload, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("وارد کردن فایل .conf")
                }
                OutlinedButton(onClick = onPaste, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.ContentPaste, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("چسباندن متن")
                }
            }
        }
    }
}

@Composable
fun ServersHeaderCard(
    state: ProtonUiState,
    onRefresh: () -> Unit,
    onPing: () -> Unit
) {
    // Sample 3: no card — a small section title, then the two actions.
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "سرورهای منتخب",
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF9A8FC7),
                modifier = Modifier.weight(1f)
            )
            Text(
                "${state.servers.size} سرور",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (state.lastRefreshLabel.isNotEmpty()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                state.lastRefreshLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onRefresh,
                enabled = !state.isLoadingServers,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("دریافت سرورهای جدید")
            }
            OutlinedButton(
                onClick = onPing,
                enabled = !state.isMeasuringPing && state.servers.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Speed, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("گرفتن پینگ")
            }
        }
        if (state.isMeasuringPing) {
            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { if (state.pingTotal > 0) state.pingProgress.toFloat() / state.pingTotal else 0f },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "پینگ: ${state.pingProgress} از ${state.pingTotal}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (state.isLoadingServers) {
            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}
@Composable
fun ServerRow(
    modifier: Modifier = Modifier,
    server: ProtonServer,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val ping = server.pingMs
    val pingLabel = when {
        ping == null -> "--"
        ping < 0L -> "Timeout"
        else -> "$ping ms"
    }
    // Dark-only colours: soft green / amber / red that stay readable on the
    // near-black luxury surfaces.
    val pingColor = when {
        ping == null -> Color(0xFF9A94AE)
        ping < 0L -> Color(0xFFFF8A80)
        ping < 160L -> Color(0xFF8BD9A4)
        ping < 400L -> Color(0xFFFFB74D)
        else -> Color(0xFFFF8A80)
    }
    val loadColor = when {
        server.load < 50 -> Color(0xFF8BD9A4)
        server.load < 80 -> Color(0xFFFFB74D)
        else -> Color(0xFFFF8A80)
    }
    // Sample 3: bordered rows on a faint white fill; selected = purple
    // border + purple tint. No card, no IP, no load % text — the bar
    // (and its colour) carries the load, like the sample.
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) Color(0xFF6D4AFF).copy(alpha = 0.14f)
        else Color.White.copy(alpha = 0.03f),
        animationSpec = tween(300),
        label = "serverRowColor"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) Color(0xFFA78BFF).copy(alpha = 0.55f)
        else Color.White.copy(alpha = 0.05f),
        animationSpec = tween(300),
        label = "serverRowBorder"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(flagEmoji(server.countryCode), fontSize = 19.sp)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(server.name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(
                listOfNotNull(
                    server.countryName.takeIf { it.isNotBlank() },
                    server.city.takeIf { it.isNotBlank() }
                ).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(pingLabel, color = pingColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFF7F78B4).copy(alpha = 0.25f))
            ) {
                Box(
                    modifier = Modifier
                        .height(4.dp)
                        .fillMaxWidth(server.load.coerceIn(0, 100) / 100f)
                        .clip(RoundedCornerShape(3.dp))
                        .background(loadColor)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------
// Manual servers — the second sub-section of the Servers tab.
// ---------------------------------------------------------------------

@Composable
private fun ManualServersSection(
    state: ProtonUiState,
    onAdd: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "سرورهای دستی",
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF9A8FC7),
                modifier = Modifier.weight(1f)
            )
            Text(
                "${state.manualServers.size} سرور",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(4.dp))
            Text("افزودن سرور دستی")
        }
        if (state.manualServers.isEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "هنوز سرور دستی اضافه نکردی؛ سرور WireGuard خودت را اینجا اضافه کن.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.manualServers.forEach { srv ->
                    ManualServerRow(
                        server = srv,
                        isSelected = state.selectedManualId == srv.id,
                        onClick = { onSelect(srv.id) },
                        onDelete = { onDelete(srv.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualServerRow(
    server: ManualServer,
    isSelected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    // Same row style as the account servers: faint white fill, purple
    // border + tint when selected.
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) Color(0xFF6D4AFF).copy(alpha = 0.14f)
        else Color.White.copy(alpha = 0.03f),
        animationSpec = tween(300),
        label = "manualRowColor"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) Color(0xFFA78BFF).copy(alpha = 0.55f)
        else Color.White.copy(alpha = 0.05f),
        animationSpec = tween(300),
        label = "manualRowBorder"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.VpnKey,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(server.name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(
                server.endpoint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "حذف سرور دستی")
        }
    }
}

@Composable
private fun AddManualServerDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, String) -> String?
) {
    var name by rememberSaveable { mutableStateOf("") }
    var endpoint by rememberSaveable { mutableStateOf("") }
    var publicKey by rememberSaveable { mutableStateOf("") }
    var presharedKey by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("افزودن سرور دستی") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("نام سرور (مثلاً سرور خودم)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text("آدرس سرور (host:port)") },
                    placeholder = { Text("1.2.3.4:51820") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = publicKey,
                    onValueChange = { publicKey = it },
                    label = { Text("کلید عمومی سرور (PublicKey)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = presharedKey,
                    onValueChange = { presharedKey = it },
                    label = { Text("کلید پیش‌اشتراکی (اختیاری)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(
                        error ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(
                    "کلید خصوصی خودت خودکار ساخته و رمزگذاری‌شده ذخیره می‌شود؛ نیازی نیست چیزی وارد کنی.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val err = onConfirm(name, endpoint, publicKey, presharedKey)
                if (err == null) {
                    onDismiss()
                } else {
                    error = err
                }
            }) { Text("افزودن") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

// ---------------------------------------------------------------------
// Accounts tab — login, logout, account info, two-account switching.
// Nothing about servers or connect lives here.
// ---------------------------------------------------------------------

@Composable
private fun AccountsTab(
    vm: ProtonViewModel,
    state: ProtonUiState,
    padding: PaddingValues,
    onOpenWebLogin: () -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var twoFaCode by remember { mutableStateOf("") }
    var showLogoutConfirm by remember { mutableStateOf<String?>(null) }
    // Classic (SRP) login hides in a collapsible drawer — the browser
    // login is the prominent one, it is the only way past CAPTCHA.
    var showClassicLogin by rememberSaveable { mutableStateOf(false) }
    val classicLoginArrowRotation by animateFloatAsState(
        targetValue = if (showClassicLogin) 180f else 0f,
        animationSpec = tween(300, easing = FastOutSlowInEasing),
        label = "classicLoginArrow"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(modifier = Modifier.height(4.dp)) }
        item {
            Text(
                "اکانت‌های پروتون",
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "با ورود به اکانت پروتون، برنامه خودش لیست سرورها را می‌گیرد و کانفیگ اتصال را خودکار می‌سازد. " +
                    "رمز عبور فقط برای ورود استفاده می‌شود و هیچ‌وقت ذخیره نمی‌شود.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Signed-in accounts.
        items(
            items = state.accounts,
            key = { it.id }
        ) { account ->
            AccountCard(
                account = account,
                onSwitch = { vm.switchAccount(account.id) },
                onLogout = { showLogoutConfirm = account.id }
            )
        }

        // Login (when a free slot exists): the in-app browser login is
        // the prominent one — it is the only way past Proton's
        // human-verification (CAPTCHA). The classic SRP login hides
        // inside a collapsible drawer below it.
        if (state.accounts.size < 2) {
            item {
                Button(
                    onClick = onOpenWebLogin,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Public, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("ورود از طریق مرورگر")
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "اگر پروتون کپچا خواست، همین‌جا داخل برنامه حلش می‌کنی؛ " +
                        "بعد از ورود، نشست به برنامه داده می‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showClassicLogin = !showClassicLogin }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "لاگین کردن معمولی",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.graphicsLayer {
                                    rotationZ = classicLoginArrowRotation
                                }
                            )
                        }
                        AnimatedVisibility(
                            visible = showClassicLogin,
                            enter = expandVertically(
                                animationSpec = tween(300, easing = FastOutSlowInEasing)
                            ) + fadeIn(animationSpec = tween(250)),
                            exit = shrinkVertically(
                                animationSpec = tween(250, easing = FastOutSlowInEasing)
                            ) + fadeOut(animationSpec = tween(200))
                        ) {
                            Column(
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                        Text(
                            if (state.accounts.isEmpty()) "ورود به پروتون" else "افزودن اکانت دوم",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("ایمیل یا نام کاربری پروتون") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email
                            )
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("رمز عبور") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            // Plain remember — never rememberSaveable: the
                            // password must not survive process death.
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password
                            )
                        )
                        AnimatedVisibility(visible = state.needs2fa) {
                            OutlinedTextField(
                                value = twoFaCode,
                                onValueChange = { twoFaCode = it },
                                label = { Text("کد دومرحله‌ای") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number
                                )
                            )
                        }
                        AnimatedVisibility(visible = state.loginError != null) {
                            Text(
                                state.loginError ?: "",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            onClick = {
                                if (state.needs2fa) {
                                    vm.submit2fa(twoFaCode.trim())
                                } else {
                                    vm.login(username.trim(), password)
                                }
                            },
                            enabled = !state.isLoggingIn &&
                                username.isNotBlank() &&
                                (state.needs2fa || password.isNotBlank()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val loginLabel = when {
                                state.isLoggingIn -> "در حال ورود…"
                                state.needs2fa -> "تایید کد دومرحله‌ای"
                                else -> "ورود"
                            }
                            AnimatedContent(
                                targetState = loginLabel to state.isLoggingIn,
                                transitionSpec = {
                                    fadeIn(animationSpec = tween(250)) togetherWith
                                        fadeOut(animationSpec = tween(200))
                                },
                                label = "loginButtonLabel"
                            ) { (label, loggingIn) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (loggingIn) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text(label)
                                }
                            }
                        }
                        Text(
                            "رمز عبور فقط برای ورود استفاده می‌شود؛ روی گوشی ذخیره نمی‌شود.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Text(
                    "حداکثر ۲ اکانت می‌شود داشت. برای اضافه کردن اکانت جدید، اول از یکی خارج شو.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item {
            Text(
                "برای گرفتن سرورهای رایگان، اکانت رایگان پروتون هم کافی است.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    val logoutId = showLogoutConfirm
    if (logoutId != null) {
        val account = state.accounts.firstOrNull { it.id == logoutId }
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = null },
            title = { Text("خروج از اکانت؟") },
            text = {
                Text(
                    "از اکانت ${account?.username ?: ""} خارج می‌شوی؛ " +
                        "توکن و کلیدهای ذخیره‌شده‌اش پاک می‌شود."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutConfirm = null
                    vm.logout(logoutId)
                }) { Text("خارج شو") }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = null }) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun AccountCard(
    account: AccountInfo,
    onSwitch: () -> Unit,
    onLogout: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (account.isActive) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    account.username,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (account.isActive) {
                    FilterChip(
                        selected = true,
                        onClick = {},
                        label = { Text("فعال") }
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!account.isActive) {
                    OutlinedButton(onClick = onSwitch) { Text("جابه‌جایی به این اکانت") }
                }
                TextButton(onClick = onLogout) { Text("خروج") }
            }
        }
    }
}

/** "1.0.1" -> "۱٫۰٫۱" (Persian digits, for the version line). */
private fun toPersianDigits(input: String): String {
    val digits = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
    return input.map {
        when {
            it in '0'..'9' -> digits[it - '0']
            it == '.' -> '٫'
            else -> it
        }
    }.joinToString("")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("درباره برنامه", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "بازگشت")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(24.dp))
            // Dark luxury: soft purple halo behind the shield.
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ),
                contentAlignment = Alignment.Center
            ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text("پروتون VPN", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                // Real version from the build (1.0.1, 1.0.2, …) — never a
                // hardcoded string, so the About screen proves which
                // build is actually installed.
                "نسخه ${toPersianDigits(BuildConfig.VERSION_NAME)} • فقط پروتون",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(24.dp))

            // About the app card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("درباره برنامه", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "پروتون VPN فقط برای پروتون است: بعد از ورود به اکانتت، لیست سرورهای رایگان را از خود پروتون می‌گیرد، " +
                            "پینگ واقعی سرورها را اندازه می‌گیرد و کانفیگ اتصال را خودکار می‌سازد تا با WireGuard واقعی وصل شوی. " +
                            "هیچ اتصال الکی‌ای نشان نمی‌دهد؛ اگر تونل برقرار نشود، همان خطای واقعی را می‌بینی.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                "این برنامه رسمی پروتون نیست و با Proton AG وابستگی ندارد.\nساخته‌شده با Kotlin و Jetpack Compose",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
