package com.ivor.openstream.presentation.license

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.ivor.openstream.data.license.LicenseManager

@Composable
fun LicenseGate(onActivate: (String) -> LicenseManager.Status) {
    var key by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("Insira sua chave de licença para desbloquear o LunzTV.") }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("LunzTV", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(12.dp))
            Text("Ativação de licença", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Chave de licença") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None)
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    message = when (onActivate(key)) {
                        LicenseManager.Status.VALID_MONTHLY -> "Licença mensal ativada. Aproveite o LunzTV!"
                        LicenseManager.Status.VALID_PERMANENT -> "Licença permanente ativada. Acesso liberado!"
                        LicenseManager.Status.EXPIRED -> "Esta licença mensal expirou."
                        LicenseManager.Status.INVALID -> "Chave inválida. Verifique e tente novamente."
                        LicenseManager.Status.NOT_ACTIVATED -> "Insira uma chave de licença."
                    }
                },
                enabled = key.isNotBlank()
            ) {
                Text("Ativar licença")
            }
        }
    }
}
