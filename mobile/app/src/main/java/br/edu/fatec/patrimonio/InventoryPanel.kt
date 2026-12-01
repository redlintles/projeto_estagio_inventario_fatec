package br.edu.fatec.patrimonio

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
fun InventoryPanel(
  inventory: JSONObject,
  progress: InventoryProgress,
  assets: List<JSONObject>,
  operations: List<PendingOperation>,
  locationName: String,
  canManage: Boolean,
  busy: Boolean,
  onComplete: () -> Unit,
  onCancel: () -> Unit,
  onSync: () -> Unit,
  onNext: () -> Unit,
  compact: Boolean = false,
) {
  val cancel =
    operations.find {
      JSONObject(it.payload).optString("_action") == "CANCEL" && it.state != "DISCARDED"
    }
  val complete =
    operations.find {
      JSONObject(it.payload).optString("_action") == "COMPLETE" && it.state != "DISCARDED"
    }
  val pending = operations.count { it.state !in listOf("SYNCED", "DISCARDED") }
  val cancelled = cancel != null || inventory.optString("status") == "CANCELLED"
  // Concluído = comando explícito do usuário ou sessão já fechada no servidor.
  val completed = !cancelled && (complete != null || inventory.optString("status") == "CLOSED")
  val open = inventory.optString("status") == "OPEN"
  val active = !cancelled && !completed && open
  var menu by remember { mutableStateOf(false) }
  val status =
    when {
      cancelled && cancel?.state == "SYNCED" -> "Cancelamento sincronizado. A sala foi liberada."
      cancelled && inventory.optString("status") == "CANCELLED" ->
        "Inventário cancelado no servidor."
      cancelled -> "Cancelamento salvo no aparelho. Sincronize para liberar a sala no servidor."
      completed && complete?.state == "SYNCED" && pending == 0 ->
        "Inventário concluído e sincronizado. A sala foi liberada."
      completed && inventory.optString("status") == "CLOSED" && pending == 0 ->
        "Inventário concluído no servidor."
      completed ->
        "Conclusão salva no aparelho. Sincronize os dados para concluir no servidor e liberar a sala."
      inventory.optString("status") == "CLOSED" -> "Inventário encerrado no servidor."
      open && progress.canComplete ->
        if (progress.initial) "Quando terminar de ler os bens da sala, toque em Concluir inventário."
        else "Todos os bens esperados têm resultado. Leia bens extras, se houver, e conclua."
      pending == 0 -> "Todos os resultados salvos até agora estão sincronizados."
      else -> "$pending envios pendentes. Os resultados locais estão preservados."
    }
  val counts =
    if (progress.initial) "Inventário inicial · ${progress.added.size} bens registrados nesta sala"
    else
      "${progress.recorded} de ${progress.total} registrados · ${progress.remaining.size} faltam"
  OutlinedCard(Modifier.fillMaxWidth()) {
    Column(
      Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text(
            locationName,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            "Iniciado em ${localDateTime(inventory.optString("startedAt"))}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (pending > 0)
          TextButton(onClick = onSync, enabled = !busy) { Text("Enviar ($pending)") }
        Box {
          IconButton(onClick = { menu = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Opções do inventário")
          }
          DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
              text = { Text("Sincronizar dados") },
              enabled = !busy,
              onClick = {
                menu = false
                onSync()
              },
            )
            DropdownMenuItem(
              text = { Text("Trocar de sala / inventário") },
              enabled = !busy,
              onClick = {
                menu = false
                onNext()
              },
            )
            if (active)
              DropdownMenuItem(
                text = { Text("Cancelar inventário", color = MaterialTheme.colorScheme.error) },
                enabled = canManage && !busy,
                onClick = {
                  menu = false
                  onCancel()
                },
              )
          }
        }
      }
      Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!progress.initial)
          LinearProgressIndicator(
            progress = { progress.fraction },
            modifier = Modifier.fillMaxWidth(),
          )
        Text(counts, style = MaterialTheme.typography.bodyMedium)
        if (!compact) {
          if (!progress.initial)
            Text(
              "${progress.found.size} encontrados · ${progress.notFound.size} não encontrados" +
                if (progress.added.isNotEmpty())
                  " · ${progress.added.size} bens fora da lista adicionados a esta sala"
                else "",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          if (progress.initial && progress.added.isEmpty() && active)
            Text(
              "Nenhum bem tinha esta sala como localização quando o inventário começou. Leia cada bem encontrado e confirme a conferência: ele passará a constar nesta localização.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          Text(status, style = MaterialTheme.typography.bodyMedium)
          operations
            .filter { it.state !in listOf("SYNCED", "DISCARDED") && it.error.isNotBlank() }
            .take(3)
            .forEach {
              Text(
                "${it.label}: ${it.error}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }
          if (active) {
            Button(
              onClick = onComplete,
              enabled = canManage && !busy && progress.canComplete,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Concluir inventário")
            }
            if (!progress.canComplete)
              Text(
                "Para concluir, registre os ${progress.remaining.size} bens que faltam (leitura ou Não encontrei).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
          } else
            OutlinedButton(onClick = onNext, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
              Text("Escolher outro inventário / localização")
            }
        }
      }
    }
  }
}

@Composable
fun InventoryExpectedList(
  inventory: JSONObject,
  progress: InventoryProgress,
  assets: List<JSONObject>,
  canManage: Boolean,
  busy: Boolean,
  onMissing: (String) -> Unit,
) {
  if (progress.remaining.isNotEmpty()) {
    SectionCard(
      "Bens que faltam encontrar",
      "Lista local da sala no início do inventário. Confirme a leitura ou informe Não encontrei para registrar um resultado.",
    ) {
      val catalog =
        (inventory.optJSONArray("expectedAssets")?.objects().orEmpty() + assets).associateBy {
          it.optString("id")
        }
      // Paginação local evita que a lista inteira ocupe a tela de coleta.
      var shown by remember(inventory.optString("id")) { mutableIntStateOf(10) }
      progress.remaining.take(shown).forEach { id ->
        val asset = catalog[id]
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Column(Modifier.weight(1f)) {
            Text(asset?.optString("patrimony") ?: id, style = MaterialTheme.typography.titleSmall)
            Text(
              asset?.optString("description")
                ?: "Bem esperado — atualize a base para consultar a descrição."
            )
          }
          OutlinedButton(onClick = { onMissing(id) }, enabled = canManage && !busy) {
            Text("Não encontrei")
          }
        }
        HorizontalDivider()
      }
      if (shown < progress.remaining.size)
        TextButton(onClick = { shown += 20 }) {
          Text("Mostrar mais bens (${progress.remaining.size - shown})")
        }
    }
  }
}
