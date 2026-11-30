package io.github.mosyokuzgun.corvid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun LoginScreen(vm: AppViewModel) {
    var server by rememberSaveable { mutableStateOf(vm.savedServer.removePrefix("http://")) }
    var user by rememberSaveable { mutableStateOf(vm.savedUser.ifEmpty { "admin" }) }
    var pass by rememberSaveable { mutableStateOf("") }
    var remember by rememberSaveable { mutableStateOf(true) }
    var error by rememberSaveable { mutableStateOf("") }

    val submit = {
        error = ""
        vm.signIn(server, user, pass, remember) { error = it }
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // the app icon: the logo on its light tile
        androidx.compose.foundation.layout.Box(
            Modifier
                .padding(top = 24.dp)
                .size(88.dp)
                .background(androidx.compose.ui.graphics.Color(0xFFECEEF1), androidx.compose.foundation.shape.RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(io.github.mosyokuzgun.corvid.R.drawable.corvid_logo),
                contentDescription = null,
                modifier = Modifier.size(width = 66.dp, height = 43.dp),
            )
        }
        Text("Corvid", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Muted("Panelin adresi ve hesabınızla giriş yapın.")
        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            label = { Text("Sunucu") },
            placeholder = { Text("192.168.1.10:4501") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = user,
            onValueChange = { user = it },
            label = { Text("Kullanıcı adı") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it },
            label = { Text("Şifre") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Bu telefonda hatırla")
                Muted("Şifre telefonun güvenli anahtar deposuyla şifrelenip saklanır; oturum dolunca uygulama kendisi yeniden girer.")
            }
            Switch(checked = remember, onCheckedChange = { remember = it })
        }
        if (error.isNotEmpty()) Text(error, color = Tally.faultText)
        Button(
            onClick = submit,
            enabled = !vm.busy && server.isNotBlank() && user.isNotBlank() && pass.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (vm.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Giriş yap")
        }
        Muted(
            "Panel HTTP ile çalıştığı için şifre ağda şifrelenmeden gider. Evdeki ya da işyerindeki ağ dışında " +
                "(mobil veri, açık Wi-Fi) giriş yapmayın ya da sunucuya VPN ile bağlanın.",
        )
    }
}
