package io.github.mosyokuzgun.corvid

import android.os.Bundle
import android.os.SystemClock
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import io.github.mosyokuzgun.corvid.ui.AppViewModel
import io.github.mosyokuzgun.corvid.ui.Auth
import io.github.mosyokuzgun.corvid.ui.ChannelScreen
import io.github.mosyokuzgun.corvid.ui.ChannelsScreen
import io.github.mosyokuzgun.corvid.ui.CheckScreen
import io.github.mosyokuzgun.corvid.ui.CorvidTheme
import io.github.mosyokuzgun.corvid.ui.LoginScreen
import io.github.mosyokuzgun.corvid.ui.Muted
import io.github.mosyokuzgun.corvid.ui.PanelController
import io.github.mosyokuzgun.corvid.ui.PanelScreen
import io.github.mosyokuzgun.corvid.ui.Paper
import io.github.mosyokuzgun.corvid.ui.PublishScreen
import io.github.mosyokuzgun.corvid.ui.SettingsScreen
import io.github.mosyokuzgun.corvid.ui.Surround
import io.github.mosyokuzgun.corvid.ui.showFullscreen

class MainActivity : FragmentActivity() {
    private val vm: AppViewModel by viewModels()
    private var locked by mutableStateOf(false)
    private var leftAt = 0L

    private val session get() = (application as CorvidApp).session

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        locked = session.appLock && Auth.available(this)
        setContent {
            CorvidTheme {
                when {
                    locked -> Locked { unlock() }
                    vm.signedIn == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    vm.signedIn == false -> LoginScreen(vm)
                    else -> Home(vm, this)
                }
            }
        }
        if (locked) unlock()
    }

    private fun unlock() {
        Auth.ask(this, "Corvid", { locked = false })
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        // locked again after a minute away
        if (leftAt != 0L && session.appLock && Auth.available(this) && SystemClock.elapsedRealtime() - leftAt > 60_000) {
            locked = true
            unlock()
        }
    }
}

@Composable
private fun Locked(unlock: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Lock, contentDescription = null)
        Text("Corvid kilitli")
        Button(onClick = unlock) { Text("Kilidi aç") }
    }
}

private enum class Tab(val title: String) { CHANNELS("Kanallar"), PUBLISH("Yayın yap"), CHECK("Kontrol"), SETTINGS("Ayarlar") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(vm: AppViewModel, activity: FragmentActivity) {
    var tab by rememberSaveable { mutableStateOf(Tab.CHANNELS) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var panelRoute by rememberSaveable { mutableStateOf<String?>(null) }
    val panel = remember { PanelController() }
    var fullscreen by remember { mutableStateOf<FrameLayout?>(null) }
    var serverLog by rememberSaveable { mutableStateOf(false) }
    val base = vm.corvid?.api?.base ?: ""

    val toPanel: (String) -> Unit = { r -> panelRoute = r }

    // the whole panel, over everything, with a way back to the app
    panelRoute?.let { route ->
        BackHandler { if (panel.canGoBack) panel.webView?.goBack() else panelRoute = null }
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Panel") },
                    navigationIcon = { IconButton(onClick = { panelRoute = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Uygulamaya dön") } },
                    actions = { IconButton(onClick = { panel.webView?.reload() }) { Icon(Icons.Filled.Refresh, contentDescription = "Yenile") } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Surround),
                )
            },
            containerColor = Surround,
        ) { padding ->
            PanelScreen(base, route, panel, padding) { view -> fullscreen = showFullscreen(activity, view, fullscreen) }
        }
        return
    }

    val corvid = vm.corvid
    if (serverLog && corvid != null) {
        BackHandler { serverLog = false }
        io.github.mosyokuzgun.corvid.ui.LogScreen(corvid, null) { serverLog = false }
        return
    }

    val channel = vm.channels.firstOrNull { it.channelid == open }
    if (channel != null) {
        BackHandler { open = null }
        ChannelScreen(vm, channel, { open = null }, toPanel)
        return
    }

    BackHandler(enabled = tab != Tab.CHANNELS) { tab = Tab.CHANNELS }

    // sending sideways: the picture on the whole screen, like a camera
    if (tab == Tab.PUBLISH && androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
        PublishScreen(vm, androidx.compose.foundation.layout.PaddingValues())
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Image(painterResource(R.drawable.corvid_mark), contentDescription = "Corvid", modifier = Modifier.height(24.dp))
                        Text(tab.title)
                    }
                },
                actions = {
                    if (!vm.secure && vm.signedIn == true) Muted("Şifresiz", color = io.github.mosyokuzgun.corvid.ui.Tally.faultText)
                    if (tab == Tab.CHANNELS) IconButton(onClick = { vm.reload() }) { Icon(Icons.Filled.Refresh, contentDescription = "Yenile") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Surround),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Paper) {
                NavigationBarItem(tab == Tab.CHANNELS, { tab = Tab.CHANNELS }, { Icon(Icons.AutoMirrored.Filled.ViewList, null) }, label = { Text(Tab.CHANNELS.title) })
                NavigationBarItem(tab == Tab.PUBLISH, { tab = Tab.PUBLISH }, { Icon(Icons.Filled.Videocam, null) }, label = { Text(Tab.PUBLISH.title) })
                NavigationBarItem(tab == Tab.CHECK, { tab = Tab.CHECK }, { Icon(Icons.AutoMirrored.Filled.FactCheck, null) }, label = { Text(Tab.CHECK.title) })
                NavigationBarItem(tab == Tab.SETTINGS, { tab = Tab.SETTINGS }, { Icon(Icons.Filled.Settings, null) }, label = { Text(Tab.SETTINGS.title) })
            }
        },
        containerColor = Surround,
    ) { padding ->
        when (tab) {
            Tab.CHANNELS -> ChannelsScreen(vm, padding, { open = it.channelid }, toPanel)
            Tab.PUBLISH -> PublishScreen(vm, padding)
            Tab.CHECK -> CheckScreen(vm, padding, toPanel)
            Tab.SETTINGS -> SettingsScreen(vm, padding, toPanel) { serverLog = true }
        }
    }
}
