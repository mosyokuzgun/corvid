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

private enum class Tab(val title: String) { CHANNELS("Kanallar"), PUBLISH("Yayın yap"), CHECK("Kontrol") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(vm: AppViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.CHANNELS) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    val channel = vm.channels.firstOrNull { it.channelid == open }
    if (channel != null) {
        androidx.activity.compose.BackHandler { open = null }
        ChannelScreen(vm, channel) { open = null }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tab.title) },
                actions = {
                    if (tab == Tab.CHANNELS) {
                        IconButton(onClick = { vm.reload() }) { Icon(Icons.Filled.Refresh, contentDescription = "Yenile") }
                    }
                    IconButton(onClick = { vm.signOut() }) { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Çıkış yap") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Surround),
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == Tab.CHANNELS, { tab = Tab.CHANNELS }, { Icon(Icons.AutoMirrored.Filled.ViewList, null) }, label = { Text(Tab.CHANNELS.title) })
                NavigationBarItem(tab == Tab.PUBLISH, { tab = Tab.PUBLISH }, { Icon(Icons.Filled.Videocam, null) }, label = { Text(Tab.PUBLISH.title) })
                NavigationBarItem(tab == Tab.CHECK, { tab = Tab.CHECK }, { Icon(Icons.AutoMirrored.Filled.FactCheck, null) }, label = { Text(Tab.CHECK.title) })
            }
        },
        containerColor = Surround,
    ) { padding ->
        when (tab) {
            Tab.CHANNELS -> ChannelsScreen(vm, padding) { open = it.channelid }
            Tab.PUBLISH -> PublishScreen(vm, padding)
            Tab.CHECK -> CheckScreen(vm, padding)
        }
    }
}
