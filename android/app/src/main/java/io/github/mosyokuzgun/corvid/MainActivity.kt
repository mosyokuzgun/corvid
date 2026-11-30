package io.github.mosyokuzgun.corvid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.automirrored.filled.ViewList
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.mosyokuzgun.corvid.ui.AppViewModel
import io.github.mosyokuzgun.corvid.ui.ChannelScreen
import io.github.mosyokuzgun.corvid.ui.ChannelsScreen
import io.github.mosyokuzgun.corvid.ui.CheckScreen
import io.github.mosyokuzgun.corvid.ui.CorvidTheme
import io.github.mosyokuzgun.corvid.ui.LoginScreen
import io.github.mosyokuzgun.corvid.ui.PublishScreen
import io.github.mosyokuzgun.corvid.ui.Surround
import io.github.mosyokuzgun.corvid.ui.Paper
import io.github.mosyokuzgun.corvid.ui.PanelController
import io.github.mosyokuzgun.corvid.ui.PanelScreen
import io.github.mosyokuzgun.corvid.ui.showFullscreen
import android.app.Activity
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CorvidTheme {
                when (vm.signedIn) {
                    null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    false -> LoginScreen(vm)
                    true -> Home(vm)
                }
            }
        }
    }
}

private enum class Tab(val title: String) { CHANNELS("Kanallar"), PUBLISH("Yayın yap"), CHECK("Kontrol"), PANEL("Panel") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(vm: AppViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.CHANNELS) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var route by rememberSaveable { mutableStateOf("/") }
    var menu by remember { mutableStateOf(false) }
    val panel = remember { PanelController() }
    val activity = LocalContext.current as Activity
    var fullscreen by remember { mutableStateOf<FrameLayout?>(null) }
    val base = vm.corvid?.api?.base ?: ""
    val isAdmin = vm.corvid?.isAdmin == true

    val toPanel: (String) -> Unit = { r ->
        route = r
        open = null
        tab = Tab.PANEL
        panel.open(base, r)
    }

    val channel = vm.channels.firstOrNull { it.channelid == open }
    if (channel != null && tab != Tab.PANEL) {
        BackHandler { open = null }
        ChannelScreen(vm, channel, { open = null }, toPanel)
        return
    }

    BackHandler(enabled = tab != Tab.CHANNELS && !(tab == Tab.PANEL && panel.canGoBack)) { tab = Tab.CHANNELS }

    Scaffold(
        // the panel has its own header (channels, menu): no second bar above it
        topBar = {
            if (tab != Tab.PANEL) TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Image(painterResource(R.drawable.corvid_mark), contentDescription = "Corvid", modifier = Modifier.height(24.dp))
                        Text(tab.title)
                    }
                },
                actions = {
                    when (tab) {
                        Tab.CHANNELS -> IconButton(onClick = { vm.reload() }) { Icon(Icons.Filled.Refresh, contentDescription = "Yenile") }
                        Tab.PANEL -> IconButton(onClick = { panel.webView?.reload() }) { Icon(Icons.Filled.Refresh, contentDescription = "Yenile") }
                        else -> {}
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Menü") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (isAdmin) {
                                DropdownMenuItem(text = { Text("Sistem ayarları") }, leadingIcon = { Icon(Icons.Filled.Settings, null) }, onClick = {
                                    menu = false; toPanel("/settings")
                                })
                            }
                            DropdownMenuItem(text = { Text("Yardım") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.HelpOutline, null) }, onClick = {
                                menu = false; toPanel("/help")
                            })
                            DropdownMenuItem(
                                text = { Text("Çıkış yap  (${vm.savedUser})") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Logout, null) },
                                onClick = { menu = false; vm.signOut() },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Surround),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Paper) {
                NavigationBarItem(tab == Tab.CHANNELS, { tab = Tab.CHANNELS; open = null }, { Icon(Icons.AutoMirrored.Filled.ViewList, null) }, label = { Text(Tab.CHANNELS.title) })
                NavigationBarItem(tab == Tab.PUBLISH, { tab = Tab.PUBLISH }, { Icon(Icons.Filled.Videocam, null) }, label = { Text(Tab.PUBLISH.title) })
                NavigationBarItem(tab == Tab.CHECK, { tab = Tab.CHECK }, { Icon(Icons.AutoMirrored.Filled.FactCheck, null) }, label = { Text(Tab.CHECK.title) })
                NavigationBarItem(tab == Tab.PANEL, { tab = Tab.PANEL }, { Icon(Icons.Filled.Dashboard, null) }, label = { Text(Tab.PANEL.title) })
            }
        },
        containerColor = Surround,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            when (tab) {
                Tab.CHANNELS -> ChannelsScreen(vm, padding, { open = it.channelid }, toPanel)
                Tab.PUBLISH -> PublishScreen(vm, padding)
                Tab.CHECK -> CheckScreen(vm, padding, toPanel)
                Tab.PANEL -> PanelScreen(base, route, panel, padding) { view -> fullscreen = showFullscreen(activity, view, fullscreen) }
            }
        }
    }
}
