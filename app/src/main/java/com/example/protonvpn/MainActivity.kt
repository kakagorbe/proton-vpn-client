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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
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
import com.example.protonvpn.model.ProtonServer
import com.example.protonvpn.ui.AccountInfo
import com.example.protonvpn.ui.ProtonUiState
import com.example.protonvpn.ui.ProtonViewModel
import com.example.protonvpn.ui.theme.ProtonTheme
import com.example.protonvpn.vpn.VpnState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

private enum class Tab { Servers, Accounts }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtonScreen(vm: ProtonViewModel, onOpenAbout: () -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.Servers) }
    var pendingConnect by remember { mutableStateOf(false) }
    var showPasteDialog by rememberSaveable { mutableStateOf(false) }
    var pasteText by rememberSaveable { mutableStateOf("") }
    var showHelp by rememberSaveable { mutableStateOf(false) }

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("پروتون VPN", fontWeight = FontWeight.Bold)
                        Text(
                            "فقط پروتون • سرورهای رایگان",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenAbout) {
                        Icon(Icons.Default.Info, contentDescription = "درباره برنامه")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar {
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
                    label = { Text("اکانت‌ها") }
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
                Tab.Servers -> ServersTab(
                    vm = vm,
                    state = state,
                    padding = PaddingValues(0.dp),
                    showHelp = showHelp,
                    onToggleHelp = { showHelp = !showHelp },
                    onPickFile = { confPicker.launch(arrayOf("*/*")) },
                    onPaste = { showPasteDialog = true },
                    onConnectTapped = ::onConnectTapped
                )
                Tab.Accounts -> AccountsTab(
                    vm = vm,
                    state = state,
                    padding = PaddingValues(0.dp)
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
// Servers tab — clean: status + connect + update-servers + list only.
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
    onPaste: () -> Unit,
    onConnectTapped: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(modifier = Modifier.height(4.dp)) }

        // ---- Status + connect ----
        item {
            StatusCard(
                state = state,
                onConnectTapped = onConnectTapped,
                onDisconnect = { vm.disconnect() }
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
}

@Composable
fun StatusCard(
    state: ProtonUiState,
    onConnectTapped: () -> Unit,
    onDisconnect: () -> Unit
) {
    val connection = state.connectionState
    val connected = connection is VpnState.Connected
    val connecting = connection is VpnState.Connecting

    // Dark-only success colours (the app has no light mode).
    val successColor = Color(0xFF8BD9A4)
    val successContainer = Color(0xFF17301F)

    val (title, subtitle, icon, tint) = when (val c = connection) {
        is VpnState.Connected -> Quadruple(
            "متصل",
            "متصل به ${c.label}" +
                " • از ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(c.sinceMs))}",
            Icons.Default.CheckCircle,
            successColor
        )
        VpnState.Connecting -> Quadruple(
            "در حال اتصال…",
            "در حال برقراری تونل WireGuard",
            Icons.Default.Refresh,
            MaterialTheme.colorScheme.primary
        )
        is VpnState.Failed -> Quadruple(
            "خطا در اتصال",
            c.message,
            Icons.Default.ErrorOutline,
            MaterialTheme.colorScheme.error
        )
        VpnState.Disconnected -> Quadruple(
            "قطع است",
            "تونل VPN برقرار نیست؛ اینترنت تو از VPN رد نمی‌شود",
            Icons.Default.PowerSettingsNew,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    // Smooth colour glide when the connection state changes.
    val animatedTint by animateColorAsState(
        targetValue = tint,
        animationSpec = tween(400),
        label = "statusTint"
    )
    val containerColor by animateColorAsState(
        targetValue = if (connected) successContainer else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = tween(400),
        label = "statusCardColor"
    )

    // Dark luxury: a soft purple halo behind the status card.
    // Plain alpha fill only — no blur, cheap to render.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                MaterialTheme.shapes.medium
            )
            .padding(4.dp)
    ) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                MaterialTheme.shapes.medium
            ),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusIcon(icon = icon, tint = animatedTint, pulsing = connecting)
                Spacer(modifier = Modifier.width(12.dp))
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
                    label = "statusText",
                    modifier = Modifier.weight(1f)
                ) { (animatedTitle, animatedSubtitle) ->
                    Column {
                        Text(animatedTitle, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text(animatedSubtitle, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (connecting || state.isPreparingConnection) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
            }
            if (state.wasConnectedBeforeRestart && !connected && !connecting) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "دفعه قبل وصل بودی ولی برنامه بسته شد؛ برای اتصال دوباره دکمه را بزن",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                state.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(12.dp))
            val buttonLabel = when {
                connected -> "قطع اتصال (${state.selectedServer?.name ?: ""})"
                connecting || state.isPreparingConnection -> "در حال اتصال…"
                else -> "اتصال به ${state.selectedServer?.name ?: "سرور"}"
            }
            val buttonColor by animateColorAsState(
                targetValue = if (connected) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
                animationSpec = tween(400),
                label = "connectButtonColor"
            )
            // Dark luxury: soft purple glow behind the connect button.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                        MaterialTheme.shapes.extraLarge
                    )
                    .padding(3.dp)
            ) {
            Button(
                onClick = { if (connected) onDisconnect() else onConnectTapped() },
                enabled = !connecting && !state.isPreparingConnection,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.buttonColors(containerColor = buttonColor)
            ) {
                AnimatedContent(
                    targetState = buttonLabel to connected,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(250)) togetherWith
                            fadeOut(animationSpec = tween(200))
                    },
                    label = "connectButtonLabel"
                ) { (label, isConnected) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (isConnected) Icons.Default.Close else Icons.Default.VpnKey,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            }
            if (!connected && !connecting) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = when {
                        !state.isLoggedIn -> "برای اتصال اول از تب «اکانت‌ها» وارد شو"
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
    }
}

/**
 * Status icon with a gentle pulsing ring while the tunnel is connecting.
 * Cheap on purpose: only alpha + scale on a border, no blur and no
 * per-frame layout work, so it stays smooth on a low-end phone.
 */
@Composable
private fun StatusIcon(icon: ImageVector, tint: Color, pulsing: Boolean) {
    val pulse = rememberInfiniteTransition(label = "connectPulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.45f,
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
    Box(contentAlignment = Alignment.Center) {
        if (pulsing) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                        alpha = pulseAlpha
                    }
                    .border(2.dp, tint, CircleShape)
            )
        }
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(32.dp))
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("سرورهای رایگان پروتون", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        "${state.servers.size} سرور",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            if (state.lastRefreshLabel.isNotEmpty()) {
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
    // near-black luxury surfaces (the old fixed greens were too dark).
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
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = tween(300),
        label = "serverRowColor"
    )
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .then(
                if (isSelected) Modifier.border(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                    MaterialTheme.shapes.medium
                ) else Modifier
            ),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        server.countryCode.uppercase(),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontSize = 13.sp
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(server.name, fontWeight = FontWeight.Bold)
                        if (isSelected) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                Icons.Default.Check,
                                contentDescription = "انتخاب شده",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Text(
                        "${server.countryName}${if (server.city.isNotBlank()) " • ${server.city}" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(pingLabel, color = pingColor, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "بار سرور ${server.load}٪",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(84.dp)
                )
                LinearProgressIndicator(
                    progress = { server.load.coerceIn(0, 100) / 100f },
                    color = loadColor,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    server.ip,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

// ---------------------------------------------------------------------
// Accounts tab — login, logout, account info, two-account switching.
// Nothing about servers or connect lives here.
// ---------------------------------------------------------------------

@Composable
private fun AccountsTab(
    vm: ProtonViewModel,
    state: ProtonUiState,
    padding: PaddingValues
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var twoFaCode by remember { mutableStateOf("") }
    var showLogoutConfirm by remember { mutableStateOf<String?>(null) }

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

        // Login form (when a free slot exists).
        if (state.accounts.size < 2) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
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
