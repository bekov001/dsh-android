package app.dsh.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun ConnectScreen(connecting: Boolean, error: String?, onConnect: (String) -> Unit, onDemo: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().background(Ink.Bg).systemBarsPadding().imePadding().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Avatar(color = 0, face = 7, size = 56.dp)
        Spacer(Modifier.height(24.dp))
        Text("Connect to your DSH", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Paste the pairing link from Remote access on your computer.",
            color = Ink.Muted,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier.fillMaxWidth().border(1.dp, Ink.Line, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            if (url.isEmpty()) Text("https://…", color = Ink.Faint, style = MaterialTheme.typography.bodyLarge)
            BasicTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
                cursorBrush = SolidColor(Ink.Text),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onConnect(url) }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(error, color = Ink.Danger, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { onConnect(url) },
            enabled = url.isNotBlank() && !connecting,
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink.Action, contentColor = Ink.OnAction, disabledContainerColor = Ink.Raised, disabledContentColor = Ink.Faint),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (connecting) CircularProgressIndicator(Modifier.height(20.dp).padding(end = 0.dp), color = Ink.Muted, strokeWidth = 2.dp)
            else Text("Connect", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onDemo, modifier = Modifier.align(Alignment.CenterHorizontally).height(48.dp)) {
            Text("Try the demo", color = Ink.Muted, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
