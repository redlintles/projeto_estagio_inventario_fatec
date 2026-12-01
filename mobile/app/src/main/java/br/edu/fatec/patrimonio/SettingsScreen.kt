package br.edu.fatec.patrimonio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Configurações do aparelho: endereço do servidor, base local e conta. Trocar de servidor com uma
 * sessão aberta encerra a sessão, porque o token e a fila pertencem ao servidor anterior; as
 * pendências continuam guardadas e voltam a aparecer quando o servidor antigo for usado de novo.
 */
@Composable
fun SettingsScreen(
  session: Session,
  currentServer: String,
  logged: Boolean,
  busy: Boolean,
  message: String,
  assetCount: Int,
  lastRefresh: String,
  pendingCount: Int,
  onSaveServer: (String) -> Unit,
  onChangeServerLoggedIn: (String) -> Unit,
  onRefreshBase: () -> Unit,
  onSync: () -> Unit,
  onSignOut: () -> Unit,
  onClose: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  var address by remember(currentServer) { mutableStateOf(currentServer) }
  var testing by remember { mutableStateOf(false) }
  var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
  var confirmChange by remember { mutableStateOf(false) }
  val normalized = remember(address) { runCatching { normalizeApiUrl(address) }.getOrNull() }
  val valid = normalized != null
  val changed = valid && normalized != currentServer

  fun test() {
    testing = true
    testResult = null
    val target = address
    scope.launch {
      testResult =
        try {
          withContext(Dispatchers.IO) { Api(session, target).request("health") }
          true to "Servidor acessível."
        } catch (e: Exception) {
          false to friendlyError(e, "Não foi possível acessar o servidor.").message
        }
      testing = false
    }
  }

  if (confirmChange)
    AlertDialog(
      onDismissRequest = { confirmChange = false },
      title = { Text("Trocar de servidor?") },
      text = {
        Text(
          "A sessão atual será encerrada e você precisará entrar novamente no novo servidor." +
            if (pendingCount > 0)
              " Há $pendingCount pendências não enviadas ao servidor atual: elas ficam guardadas no aparelho e voltam a aparecer quando você usar esse servidor de novo."
            else ""
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            confirmChange = false
            onChangeServerLoggedIn(address)
          }
        ) {
          Text("Trocar e sair")
        }
      },
      dismissButton = { TextButton(onClick = { confirmChange = false }) { Text("Cancelar") } },
    )

  Surface(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
      Surface(tonalElevation = 2.dp) {
        Row(
          Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
          }
          Text("Configurações", style = MaterialTheme.typography.titleLarge)
        }
      }
      if (busy || testing) LinearProgressIndicator(Modifier.fillMaxWidth())
      if (message.isNotBlank())
        Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
          Text(
            message,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        SectionCard("Servidor", "Endereço da API que o aplicativo consulta.") {
          OutlinedTextField(
            address,
            {
              address = it
              testResult = null
            },
            label = { Text("Endereço da API") },
            singleLine = true,
            isError = address.isNotBlank() && !valid,
            supportingText = {
              Text(
                if (address.isNotBlank() && !valid) "Formato esperado: http://IP:PORTA/api"
                else "Ex.: http://192.168.0.10:8080/api"
              )
            },
            keyboardOptions =
              KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
          )
          testResult?.let { (ok, text) ->
            Text(
              text,
              style = MaterialTheme.typography.bodyMedium,
              color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { test() },
              enabled = valid && !testing && !busy,
              modifier = Modifier.weight(1f),
            ) {
              Text(if (testing) "Testando…" else "Testar conexão")
            }
            Button(
              onClick = {
                if (logged) confirmChange = true
                else {
                  onSaveServer(address)
                  testResult = null
                }
              },
              enabled = changed && !busy,
              modifier = Modifier.weight(1f),
            ) {
              Text("Salvar")
            }
          }
          Text(
            "No celular use o IP do computador na rede (instalação LAN: porta 8080; demo: porta 3000). 10.0.2.2 só funciona no emulador.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (logged) {
          SectionCard(
            "Base local",
            "$assetCount bens · " +
              if (lastRefresh.isBlank()) "ainda não atualizada"
              else "atualizada em ${localDateTime(lastRefresh)}",
          ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = onRefreshBase,
                enabled = !busy,
                modifier = Modifier.weight(1f),
              ) {
                Text("Atualizar base")
              }
              OutlinedButton(onClick = onSync, enabled = !busy, modifier = Modifier.weight(1f)) {
                Text(if (pendingCount > 0) "Sincronizar ($pendingCount)" else "Sincronizar")
              }
            }
          }
          SectionCard("Conta", "Sair preserva no aparelho as pendências desta conta.") {
            OutlinedButton(
              onClick = onSignOut,
              enabled = !busy,
              colors =
                ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Sair da conta")
            }
          }
        }
        Text(
          "Patrimônio Fatec · versão ${BuildConfig.VERSION_NAME}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
