package br.edu.fatec.patrimonio

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun PatrimonioApp() {
  val context = LocalContext.current
  val session = remember { Session(context) }
  val store = remember { LocalStore(context) }
  val scope = rememberCoroutineScope()
  var logged by remember { mutableStateOf(session.token.isNotBlank()) }
  var serverUrl by remember { mutableStateOf(session.apiUrl) }
  var settingsOpen by rememberSaveable { mutableStateOf(false) }
  val keyboard = LocalSoftwareKeyboardController.current
  var email by remember { mutableStateOf("") }
  var password by remember { mutableStateOf("") }
  var message by remember { mutableStateOf("") }
  // Detalhes técnicos da última falha, associados ao texto exibido: se outra
  // mensagem substituir a do erro, o botão "Detalhes" some sozinho.
  var messageDetails by remember { mutableStateOf("" to "") }
  var showDetails by remember { mutableStateOf(false) }
  fun showError(e: Throwable, fallback: String = "") {
    val friendly = friendlyError(e, fallback)
    message = friendly.message
    messageDetails = friendly.message to friendly.details
  }
  var busy by remember { mutableStateOf(false) }
  var tab by rememberSaveable {
    mutableStateOf(
      if (session.can("inventories.view")) "Inventário"
      else if (session.can("assets.view")) "Identificar" else "Ajuda"
    )
  }
  val contentScroll = rememberScrollState()
  var refresh by remember { mutableIntStateOf(0) }
  var assets by remember { mutableStateOf(store.snapshot("assets").objects()) }
  var locations by remember { mutableStateOf(store.snapshot("locations").objects()) }
  var units by remember { mutableStateOf(store.snapshot("units").objects()) }
  var inventories by remember { mutableStateOf(store.snapshot("inventories").objects()) }
  var inventoryId by rememberSaveable {
    mutableStateOf(
      store.snapshot("active-inventory").objects().firstOrNull()?.optString("id") ?: ""
    )
  }
  var cancelInventoryDialog by remember { mutableStateOf(false) }
  var missingAssetId by remember { mutableStateOf<String?>(null) }
  var completionSplash by remember { mutableStateOf(false) }
  var completeInventoryDialog by remember { mutableStateOf(false) }
  var locationId by rememberSaveable { mutableStateOf("") }
  var code by rememberSaveable { mutableStateOf("") }
  var candidates by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
  var lastRefresh by remember {
    mutableStateOf(store.snapshot("metadata").objects().firstOrNull()?.optString("updatedAt") ?: "")
  }
  var selected by
    rememberSaveable(
      stateSaver =
        Saver<JSONObject?, String>(save = { it?.toString() }, restore = { JSONObject(it) })
    ) {
      mutableStateOf<JSONObject?>(null)
    }
  var scanner by remember { mutableStateOf(false) }
  var divergenceType by rememberSaveable { mutableStateOf("") }
  var found by rememberSaveable { mutableStateOf("") }
  var notes by rememberSaveable { mutableStateOf("") }
  var photoPath by rememberSaveable { mutableStateOf<String?>(null) }
  var takingPhoto by
    rememberSaveable(
      stateSaver = Saver<File?, String>(save = { it?.absolutePath }, restore = { File(it) })
    ) {
      mutableStateOf<File?>(null)
    }
  var captureScope by rememberSaveable { mutableStateOf("") }
  var archiveOperation by remember { mutableStateOf<PendingOperation?>(null) }
  var evaluated by rememberSaveable { mutableStateOf(false) }
  var condition by rememberSaveable { mutableIntStateOf(3) }

  val photo =
    rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
      val file = takingPhoto
      if (
        success &&
          file != null &&
          captureScope == "${session.userId}|${session.apiUrl}|${selected?.optString("id")}"
      ) {
        scope.launch {
          busy = true
          try {
            withContext(Dispatchers.IO) { PhotoPreparation.prepare(file) }
            if (
              captureScope == "${session.userId}|${session.apiUrl}|${selected?.optString("id")}"
            ) {
              photoPath?.let { File(it).delete() }
              photoPath = file.absolutePath
            } else file.delete()
          } catch (e: Exception) {
            file.delete()
            showError(e, "Não foi possível preparar a foto. Tire a foto novamente.")
          } finally {
            busy = false
          }
        }
      } else file?.delete()
    }
  val photoPermission =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted)
        takingPhoto?.let {
          photo.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", it))
        }
      else message = "Permita a câmera para registrar a foto."
    }
  fun work(block: suspend () -> Unit) {
    if (busy) return
    busy = true
    message = ""
    scope.launch {
      try {
        block()
      } catch (e: Exception) {
        showError(e, "Falha de comunicação. Os registros locais foram preservados.")
      } finally {
        busy = false
        refresh++
      }
    }
  }
  suspend fun reload() {
    val api = Api(session)
    val data =
      withContext(Dispatchers.IO) {
        session.updateAccess(JSONObject(api.request("auth/me")))
        listOf("assets", "locations", "units", "inventories").associateWith { name ->
          if (
            (name == "locations" && !session.can("locations.view")) ||
              (name == "units" && !session.can("units.view")) ||
              (name == "assets" && !session.can("assets.view")) ||
              (name == "inventories" && !session.can("inventories.view"))
          )
            JSONArray()
          else if (name != "assets") JSONArray(api.request(name))
          else {
            val combined = JSONArray()
            var offset = 0
            do {
              val page = JSONArray(api.request("assets?offset=$offset&limit=1000"))
              page.objects().forEach { combined.put(it) }
              offset += page.length()
            } while (page.length() == 1000)
            combined
          }
        }
      }
    val previousInventories = inventories.associateBy { it.optString("id") }
    val mergedInventories =
      data
        .getValue("inventories")
        .objects()
        .map { fresh ->
          previousInventories[fresh.optString("id")]?.let { previous ->
            if (previous.has("items")) fresh.put("items", previous.getJSONArray("items"))
            if (previous.has("expectedAssets"))
              fresh.put("expectedAssets", previous.getJSONArray("expectedAssets"))
          }
          fresh
        }
        .toMutableList()
    if (inventoryId.isNotBlank()) {
      val detail =
        withContext(Dispatchers.IO) { JSONObject(api.request("inventories/$inventoryId")) }
      val index = mergedInventories.indexOfFirst { it.optString("id") == inventoryId }
      if (index >= 0) mergedInventories[index] = detail
    }
    val completeData = data + ("inventories" to JSONArray(mergedInventories))
    val updatedAt = Instant.now().toString()
    val stored = withContext(Dispatchers.IO) { store.cacheBase(completeData, updatedAt) }
    assets = stored.getValue("assets").objects()
    locations = stored.getValue("locations").objects()
    units = stored.getValue("units").objects()
    inventories = stored.getValue("inventories").objects()
    lastRefresh = updatedAt
    if (tab == "Inventário" && !session.can("inventories.view"))
      tab = if (session.can("assets.view")) "Identificar" else "Ajuda"
    if (tab == "Identificar" && !session.can("assets.view")) tab = "Ajuda"
    selected =
      selected?.let { previous -> assets.find { it.optString("id") == previous.optString("id") } }
    if (inventories.none { it.optString("id") == inventoryId }) inventoryId = ""
    if (locations.none { it.optString("id") == locationId && it.optBoolean("active") })
      locationId = ""
  }
  fun lookup(value: String) {
    photoPath?.let { File(it).delete() }
    photoPath = null
    evaluated = false
    condition = 3
    divergenceType = ""
    found = ""
    notes = ""
    code = value.trim()
    val exact = assets.filter { it.optString("patrimony") == code || it.optString("id") == code }
    val matches =
      if (exact.isNotEmpty()) exact else assets.filter { it.optString("uniqueCode") == code }
    candidates = if (matches.size > 1) matches else emptyList()
    selected = matches.singleOrNull()
    message =
      when {
        matches.size > 1 ->
          "Código compartilhado por ${matches.size} ativos. Digite o NroPatrimonio da etiqueta para identificar o bem correto."
        selected == null ->
          "Código lido: $code. Nenhum ativo encontrado na base local. Atualize a base ou confira a etiqueta."
        else -> "Ativo encontrado para o código $code."
      }
    scanner = false
  }
  /** Limpa o bem em revisão e volta para a barra de leitura. */
  fun resetReading() {
    photoPath?.let { File(it).delete() }
    photoPath = null
    selected = null
    candidates = emptyList()
    evaluated = false
    condition = 3
    divergenceType = ""
    found = ""
    notes = ""
    code = ""
  }
  /**
   * Encerra a sessão preservando a fila. Com [newServer], troca o endereço depois de tentar revogar
   * a sessão no servidor anterior.
   */
  fun signOut(newServer: String? = null) {
    work {
      val revoked =
        withContext(Dispatchers.IO) {
          try {
            Api(session).request("auth/logout", JSONObject())
            true
          } catch (e: ApiFailure) {
            e.status == 401
          } catch (_: Exception) {
            false
          }
        }
      session.token = ""
      logged = false
      assets = emptyList()
      locations = emptyList()
      units = emptyList()
      inventories = emptyList()
      store.clearSnapshots()
      resetReading()
      lastRefresh = ""
      scanner = false
      inventoryId = ""
      locationId = ""
      if (newServer != null) {
        session.apiUrl = newServer
        serverUrl = session.apiUrl
      }
      settingsOpen = false
      message =
        when {
          newServer != null ->
            "Servidor alterado para ${session.apiUrl}. Entre com sua conta neste servidor."
          revoked -> "Sessões da conta encerradas no servidor. Pendências preservadas."
          else ->
            "Saída local concluída sem conexão. As sessões do servidor expiram ou podem ser revogadas pelo administrador. Pendências preservadas."
        }
    }
  }
  LaunchedEffect(logged) {
    if (logged) {
      while (true) {
        delay(3000)
        refresh++
        assets = store.snapshot("assets").objects()
        inventories = store.snapshot("inventories").objects()
      }
    }
  }
  @Suppress("UNUSED_VARIABLE") val inventoryRevision = refresh
  val currentInventory = inventories.find { it.optString("id") == inventoryId }
  val inventoryOperations =
    if (logged && inventoryId.isNotBlank())
      store.operations(session.userId).filter { it.inventoryId == inventoryId }
    else emptyList()
  val expectedIds =
    currentInventory
      ?.optJSONArray("expectedIds")
      ?.let { rows -> (0 until rows.length()).map { rows.getString(it) } }
      .orEmpty()
  val progress =
    inventoryProgress(
      expectedIds,
      currentInventory?.optJSONArray("items")?.objects().orEmpty().associate {
        it.optString("assetId") to it.optString("result")
      },
      inventoryOperations
        .filter { it.assetId.isNotBlank() }
        .map {
          LocalInventoryResult(it.assetId, JSONObject(it.payload).optBoolean("notFound"), it.state)
        },
    )
  val cancelRequested =
    inventoryOperations.any {
      JSONObject(it.payload).optString("_action") == "CANCEL" && it.state != "DISCARDED"
    }
  val completeRequested =
    inventoryOperations.any {
      JSONObject(it.payload).optString("_action") == "COMPLETE" && it.state != "DISCARDED"
    }
  // A coleta não depende da lista esperada: uma sala sem bens localizados (inventário inicial)
  // ou bens extras encontrados após a lista esvaziar continuam podendo ser registrados.
  val collecting =
    currentInventory?.optString("status") == "OPEN" &&
      currentInventory.has("items") &&
      !cancelRequested &&
      !completeRequested
  val canManageInventory =
    session.can("inventories.manage") &&
      (currentInventory?.optString("userId") == session.userId || session.role == "ADMIN")
  LaunchedEffect(logged, inventoryId) {
    if (logged)
      store.cache("active-inventory", JSONArray().put(JSONObject().put("id", inventoryId)))
  }
  // Ao registrar o último bem esperado, avisa uma vez; a conclusão é sempre um comando explícito,
  // para que bens extras da sala ainda possam ser lidos.
  LaunchedEffect(inventoryId, refresh, currentInventory?.optString("status")) {
    if (
      logged &&
        currentInventory?.optString("status") == "OPEN" &&
        currentInventory.has("items") &&
        !progress.initial &&
        progress.remaining.isEmpty() &&
        !cancelRequested &&
        !completeRequested &&
        canManageInventory &&
        store.snapshot("completion-$inventoryId").length() == 0
    ) {
      completionSplash = true
      store.cache("completion-$inventoryId", JSONArray().put(JSONObject().put("shown", true)))
    }
  }
  fun completeInventory() {
    store.queueInventoryAction(session.userId, inventoryId, "COMPLETE")
    completeInventoryDialog = false
    completionSplash = false
    selected = null
    scanner = false
    photoPath?.let { File(it).delete() }
    photoPath = null
    refresh++
    SyncWorker.schedule(context)
    message = "Conclusão salva. Sincronize para concluir no servidor e liberar a sala."
  }
  fun confirmReading(asset: JSONObject) {
    if (store.hasReading(session.userId, inventoryId, asset.getString("id"))) {
      message = "Este ativo já tem uma conferência registrada localmente."
      return
    }
    val input =
      JSONObject()
        .put("assetId", asset.getString("id"))
        .put("expectedVersion", asset.getInt("version"))
        .put("observedAt", Instant.now().toString())
    if (evaluated && divergenceType.isBlank()) input.put("condition", condition)
    if (divergenceType.isNotBlank())
      input.put(
        "divergence",
        JSONObject().put("type", divergenceType).put("foundDescription", found).put("notes", notes),
      )
    store.queue(
      session.userId,
      inventoryId,
      asset.getString("id"),
      input,
      photoPath,
      "${asset.optString("patrimony")} · ${asset.optString("description")}",
    )
    SyncWorker.schedule(context)
    // A foto agora pertence à fila: não pode ser apagada pelo resetReading().
    photoPath = null
    resetReading()
    refresh++
    message = "Conferência salva no aparelho. Será sincronizada quando houver conexão."
  }
  fun savePhoto(asset: JSONObject) {
    work {
      store.queue(
        session.userId,
        "",
        asset.getString("id"),
        JSONObject(),
        photoPath,
        "${asset.optString("patrimony")} · ${asset.optString("description")}",
      )
      photoPath = null
      SyncWorker.schedule(context)
      message = "Foto salva para envio. Acompanhe em Pendências."
    }
  }
  fun openInventory(chosenId: String) {
    selected = null
    photoPath?.let { File(it).delete() }
    photoPath = null
    work {
      val cached = inventories.find { i -> i.optString("id") == chosenId }
      val detail =
        try {
          withContext(Dispatchers.IO) { JSONObject(Api(session).request("inventories/$chosenId")) }
        } catch (e: Exception) {
          cached?.takeIf { row -> row.has("items") } ?: throw e
        }
      inventories = inventories.map { row -> if (row.optString("id") == chosenId) detail else row }
      store.cache("inventories", JSONArray(inventories))
      inventoryId = chosenId
      locationId = detail.optString("locationId")
    }
  }
  if (completeInventoryDialog)
    AlertDialog(
      onDismissRequest = { completeInventoryDialog = false },
      title = { Text("Concluir inventário?") },
      text = {
        Text(
          (if (progress.initial)
            "Inventário inicial: ${progress.added.size} bens serão registrados nesta sala."
          else
            "${progress.found.size} encontrados · ${progress.notFound.size} não encontrados · ${progress.added.size} adicionados à sala.") +
            " Depois de concluir, novas leituras nesta sala exigem outro inventário."
        )
      },
      confirmButton = {
        TextButton(onClick = { completeInventory() }) { Text("Concluir inventário") }
      },
      dismissButton = {
        TextButton(onClick = { completeInventoryDialog = false }) { Text("Continuar lendo") }
      },
    )
  if (cancelInventoryDialog)
    AlertDialog(
      onDismissRequest = { cancelInventoryDialog = false },
      title = { Text("Cancelar inventário?") },
      text = {
        Text(
          "Os resultados já aceitos pelo servidor serão preservados. Leituras locais ainda não enviadas serão arquivadas após o cancelamento. Se estiver offline, a sala continuará bloqueada até sincronizar o pedido."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            store.queueInventoryAction(session.userId, inventoryId, "CANCEL")
            cancelInventoryDialog = false
            completionSplash = false
            selected = null
            scanner = false
            photoPath?.let { File(it).delete() }
            photoPath = null
            refresh++
            SyncWorker.schedule(context)
            message =
              "Cancelamento salvo. Acompanhe a sincronização para confirmar a liberação da sala."
          }
        ) {
          Text("Confirmar cancelamento")
        }
      },
      dismissButton = {
        TextButton(onClick = { cancelInventoryDialog = false }) { Text("Continuar inventário") }
      },
    )
  missingAssetId?.let { id ->
    val asset =
      assets.find { it.optString("id") == id }
        ?: currentInventory?.optJSONArray("expectedAssets")?.objects()?.find {
          it.optString("id") == id
        }
    AlertDialog(
      onDismissRequest = { missingAssetId = null },
      title = { Text("Bem não encontrado?") },
      text = {
        Text(
          "${asset?.optString("patrimony") ?: id} · ${asset?.optString("description") ?: "Bem esperado"}. Esta ausência será registrada sem dar baixa nem mudar a localização oficial."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            store.queue(
              session.userId,
              inventoryId,
              id,
              JSONObject()
                .put("assetId", id)
                .put("notFound", true)
                .put("observedAt", Instant.now().toString()),
              null,
              "${asset?.optString("patrimony") ?: id} · Não encontrado",
            )
            missingAssetId = null
            selected = null
            refresh++
            SyncWorker.schedule(context)
          }
        ) {
          Text("Registrar não encontrado")
        }
      },
      dismissButton = { TextButton(onClick = { missingAssetId = null }) { Text("Voltar à busca") } },
    )
  }
  if (completionSplash)
    Dialog(
      onDismissRequest = { completionSplash = false },
      properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
      Surface(Modifier.fillMaxSize(), color = Color(0xFFE3F3F1), contentColor = Color(0xFF12323D)) {
        Column(
          Modifier.padding(32.dp),
          verticalArrangement = Arrangement.Center,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text("✓", style = MaterialTheme.typography.displayLarge)
          Text("Lista esperada concluída", style = MaterialTheme.typography.headlineLarge)
          Text(
            "${progress.found.size} encontrados · ${progress.notFound.size} não encontrados · ${progress.total} esperados"
          )
          Text(
            "Todos os bens esperados têm resultado. Se houver outros bens nesta sala, continue lendo para registrá-los aqui; depois conclua o inventário e sincronize."
          )
          Button(onClick = { completeInventory() }, enabled = canManageInventory) {
            Text("Concluir inventário")
          }
          OutlinedButton(onClick = { completionSplash = false }) {
            Text("Continuar lendo bens da sala")
          }
        }
      }
    }
  DisposableEffect(Unit) { onDispose { store.close() } }
  LaunchedEffect(tab) { contentScroll.scrollTo(0) }
  LaunchedEffect(selected?.optString("id")) {
    if (selected != null) contentScroll.animateScrollTo(0)
  }
  archiveOperation?.let { operation ->
    AlertDialog(
      onDismissRequest = { archiveOperation = null },
      title = { Text("Arquivar tentativa?") },
      text = {
        Text(
          "Esta tentativa deixará de ser enviada. O registro local será mantido para revisão e os dados do servidor não serão alterados. Confira o portal antes de registrar outra conferência."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            store.state(operation.id, "DISCARDED", operation.error)
            archiveOperation = null
            refresh++
          }
        ) {
          Text("Arquivar tentativa")
        }
      },
      dismissButton = { TextButton(onClick = { archiveOperation = null }) { Text("Cancelar") } },
    )
  }
  if (scanner && logged) {
    Dialog(
      onDismissRequest = { scanner = false },
      properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
      Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
        Box(Modifier.fillMaxSize()) {
          BarcodeCamera(Modifier.fillMaxSize()) { lookup(it) }
          Surface(
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
            color = Color.Black.copy(alpha = 0.75f),
            contentColor = Color.White,
          ) {
            Column(Modifier.statusBarsPadding().padding(20.dp)) {
              Text("Ler código de barras", style = MaterialTheme.typography.titleLarge)
              Text(
                "Enquadre a etiqueta inteira. A leitura fecha a câmera e abre o bem para revisão."
              )
            }
          }
          Button(
            onClick = { scanner = false },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp),
          ) {
            Text("Fechar câmera / digitar código")
          }
        }
      }
    }
  }
  BackHandler(enabled = settingsOpen) { settingsOpen = false }
  if (settingsOpen) {
    SettingsScreen(
      session = session,
      currentServer = serverUrl,
      logged = logged,
      busy = busy,
      message = message,
      assetCount = assets.size,
      lastRefresh = lastRefresh,
      pendingCount =
        if (logged)
          store.operations(session.userId).count { it.state != "SYNCED" && it.state != "DISCARDED" }
        else 0,
      onSaveServer = {
        session.apiUrl = it
        serverUrl = session.apiUrl
        message = "Servidor salvo: ${session.apiUrl}"
      },
      onChangeServerLoggedIn = { signOut(it) },
      onRefreshBase = {
        work {
          reload()
          message = "Base local atualizada."
        }
      },
      onSync = {
        SyncWorker.schedule(context)
        refresh++
        message = "Sincronização agendada. Consulte as pendências."
      },
      onSignOut = { signOut() },
      onClose = { settingsOpen = false },
    )
    return
  }
  Scaffold(
    topBar = {
      Surface(tonalElevation = 2.dp) {
        Row(
          Modifier.fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text("Patrimônio Fatec", style = MaterialTheme.typography.titleLarge)
            Text(
              if (logged) tab else "Acesso ao sistema",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(onClick = { settingsOpen = true }) {
            Icon(Icons.Filled.Settings, contentDescription = "Configurações")
          }
        }
      }
    },
    bottomBar = {
      if (logged)
        NavigationBar {
          listOf("Inventário" to "✓", "Identificar" to "▣", "Pendências" to "↻", "Ajuda" to "?")
            .filter { (name, _) -> name != "Inventário" || session.can("inventories.view") }
            .filter { (name, _) -> name != "Identificar" || session.can("assets.view") }
            .forEach { (name, symbol) ->
              NavigationBarItem(
                selected = tab == name,
                onClick = {
                  tab = name
                  scanner = false
                  message = ""
                },
                icon = { Text(symbol, style = MaterialTheme.typography.titleLarge) },
                label = { Text(name) },
              )
            }
        }
    },
  ) { insets ->
    Column(Modifier.fillMaxSize().padding(insets).imePadding()) {
      if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
      if (message.isNotBlank())
        Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
          Row(
            Modifier.fillMaxWidth().padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              message,
              modifier = Modifier.weight(1f).padding(vertical = 10.dp),
              style = MaterialTheme.typography.bodyMedium,
            )
            if (messageDetails.first == message && messageDetails.second.isNotBlank())
              TextButton(onClick = { showDetails = true }) { Text("Detalhes") }
            TextButton(onClick = { message = "" }) { Text("Fechar") }
          }
        }
      if (showDetails && messageDetails.first == message)
        AlertDialog(
          onDismissRequest = { showDetails = false },
          title = { Text("Detalhes técnicos") },
          text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
              Text(
                "Informações para o responsável pelo sistema. Ao relatar o problema, envie este texto.",
                style = MaterialTheme.typography.bodySmall,
              )
              Spacer(Modifier.height(8.dp))
              SelectionContainer {
                Text(
                  messageDetails.second,
                  fontFamily = FontFamily.Monospace,
                  style = MaterialTheme.typography.bodySmall,
                )
              }
            }
          },
          confirmButton = {
            TextButton(
              onClick = {
                context
                  .getSystemService(ClipboardManager::class.java)
                  ?.setPrimaryClip(
                    ClipData.newPlainText(
                      "Detalhes do erro",
                      "${messageDetails.first}\n\n${messageDetails.second}",
                    )
                  )
                showDetails = false
              }
            ) {
              Text("Copiar")
            }
          },
          dismissButton = { TextButton(onClick = { showDetails = false }) { Text("Fechar") } },
        )
      // A coluna ocupa ao menos a altura visível: estados vazios usam o espaço livre (weight)
      // em vez de deixar a tela com conteúdo só no topo.
      BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
      val viewport = maxHeight
      Column(
        Modifier.fillMaxWidth()
          .verticalScroll(contentScroll)
          .heightIn(min = viewport)
          .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        if (!logged) {
          SectionHeading(
            "Entrar na sua conta",
            "Conecte-se para baixar a base e preparar o inventário. As conferências poderão ser feitas offline depois.",
          )
          OutlinedCard(Modifier.fillMaxWidth()) {
            Row(
              Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(Modifier.weight(1f)) {
                Text(
                  "Servidor",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  serverUrl,
                  style = MaterialTheme.typography.bodyMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              TextButton(onClick = { settingsOpen = true }) { Text("Alterar") }
            }
          }
          OutlinedTextField(
            email,
            { email = it },
            label = { Text("E-mail") },
            singleLine = true,
            keyboardOptions =
              KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            password,
            { password = it },
            label = { Text("Senha") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            keyboardOptions =
              KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
          )
          Button(
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            onClick = {
              work {
                val login =
                  withContext(Dispatchers.IO) {
                    JSONObject(
                      Api(session)
                        .request(
                          "auth/login",
                          JSONObject().put("email", email.trim()).put("password", password),
                        )
                    )
                  }
                val id = login.getJSONObject("user").getString("id")
                if (session.userId != id) store.clearSnapshots()
                session.token = login.getString("token")
                session.userId = id
                session.updateAccess(login.getJSONObject("user"))
                inventoryId =
                  store.snapshot("active-inventory").objects().firstOrNull()?.optString("id") ?: ""
                password = ""
                logged = true
                reload()
                tab =
                  if (session.can("inventories.view")) "Inventário"
                  else if (session.can("assets.view")) "Identificar" else "Ajuda"
                SyncWorker.schedule(context)
              }
            },
          ) {
            Text("Entrar")
          }
        } else {
          if ((tab == "Inventário" || tab == "Identificar") && selected == null)
            BaseStatusRow(assets.size, lastRefresh, busy) {
              work {
                reload()
                message = "Base local atualizada."
              }
            }
          if (tab == "Ajuda") {
            MobileHelp()
          } else if (tab == "Pendências") {
            @Suppress("UNUSED_VARIABLE") val revision = refresh
            val operations = store.operations(session.userId)
            SectionHeading(
              "Acompanhar envios",
              "${operations.count {it.state!="SYNCED"&&it.state!="DISCARDED"}} pendências desta conta neste servidor. Leituras e fotos são preservadas até o envio.",
            )
            Button(
              modifier = Modifier.fillMaxWidth(),
              onClick = {
                SyncWorker.schedule(context)
                message = "Sincronização agendada. Aguarde a atualização dos estados."
              },
            ) {
              Text("Sincronizar agora")
            }
            if (operations.isEmpty())
              Text("Nenhuma conferência registrada nesta conta. Comece pela aba Inventário.")
            operations.forEach { op ->
              Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Text(
                    op.label.ifBlank {
                      assets
                        .find { it.optString("id") == op.assetId }
                        ?.let { "${it.optString("patrimony")} · ${it.optString("description")}" }
                        ?: "Bem registrado anteriormente"
                    }
                  )
                  Text(
                    if (op.inventoryId.isBlank()) "Coleta de foto" else "Conferência de inventário",
                    style = MaterialTheme.typography.labelMedium,
                  )
                  if (op.createdAt.isNotBlank())
                    Text(localDateTime(op.createdAt), style = MaterialTheme.typography.bodySmall)
                  Text(
                    syncStateLabel(op.state, op.inventoryId.isBlank()),
                    style = MaterialTheme.typography.labelLarge,
                  )
                  if (op.error.isNotBlank()) Text(op.error)
                  if (op.state in listOf("BLOCKED", "PHOTO_ERROR")) {
                    OutlinedButton(
                      modifier = Modifier.fillMaxWidth(),
                      onClick = {
                        store.state(
                          op.id,
                          if (op.state == "PHOTO_ERROR") "PHOTO_PENDING" else "PENDING",
                        )
                        SyncWorker.schedule(context)
                        refresh++
                      },
                    ) {
                      Text("Tentar envio novamente")
                    }
                  }
                  if (op.state in listOf("CONFLICT", "ERROR")) {
                    Text(
                      "Revise os dados atuais antes de registrar uma nova conferência. A operação original permanece no histórico local."
                    )
                    OutlinedButton(
                      modifier = Modifier.fillMaxWidth(),
                      onClick = { archiveOperation = op },
                    ) {
                      Text("Arquivar tentativa para revisão")
                    }
                  }
                }
              }
            }
          } else {
            if (tab == "Inventário" && currentInventory == null) {
              if (!session.can("inventories.manage"))
                Text(
                  "Sua conta não possui a tarefa de realizar inventários. Solicite ao administrador; as pendências existentes serão preservadas."
                )
              SectionCard(
                "Preparar a conferência",
                "Escolha a sala para iniciar um inventário novo (requer conexão) ou retome um aberto abaixo.",
              ) {
                SelectField(
                  "Localização",
                  locations
                    .filter { it.optBoolean("active") }
                    .map { it.getString("id") to locationLabel(it, units) },
                  locationId,
                ) {
                  photoPath?.let { path -> File(path).delete() }
                  photoPath = null
                  locationId = it
                  inventoryId = ""
                  selected = null
                }
                Button(
                  modifier = Modifier.fillMaxWidth(),
                  enabled = !busy && locationId.isNotBlank() && session.can("inventories.manage"),
                  onClick = {
                    work {
                      val data =
                        withContext(Dispatchers.IO) {
                          JSONObject(
                            Api(session)
                              .request("inventories", JSONObject().put("locationId", locationId))
                          )
                        }
                      inventoryId = data.getString("id")
                      inventories = inventories + data
                      store.cache("inventories", JSONArray(inventories))
                      message = "Inventário preparado. Agora é possível conferir sem internet."
                    }
                  },
                ) {
                  Text("Preparar novo inventário")
                }
              }
              val openInventories =
                inventories.filter {
                  it.optString("status") == "OPEN" &&
                    (it.optString("userId") == session.userId || session.role == "ADMIN") &&
                    (locationId.isBlank() || it.optString("locationId") == locationId)
                }
              if (openInventories.isNotEmpty()) {
                Text(
                  if (locationId.isBlank()) "Retomar inventário aberto"
                  else "Inventários abertos nesta sala",
                  style = MaterialTheme.typography.titleMedium,
                )
                openInventories.take(10).forEach { inv ->
                  OutlinedCard(
                    onClick = { openInventory(inv.getString("id")) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                      Column(Modifier.weight(1f)) {
                        Text(
                          locations
                            .find { it.optString("id") == inv.optString("locationId") }
                            ?.let { locationLabel(it, units) } ?: "Localização",
                          style = MaterialTheme.typography.titleSmall,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                          "Iniciado em ${localDateTime(inv.optString("startedAt"))}",
                          style = MaterialTheme.typography.bodySmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                      Text(
                        "Retomar",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                      )
                    }
                  }
                }
              } else
                EmptyState(
                  "✓",
                  "Nenhum inventário aberto",
                  "Escolha a localização acima e toque em Preparar novo inventário. Depois de preparado, a conferência funciona sem internet.",
                )
            }
            if (tab == "Inventário" && currentInventory != null && currentInventory.has("items")) {
              InventoryPanel(
                currentInventory,
                progress,
                assets,
                inventoryOperations,
                locations
                  .find { it.optString("id") == currentInventory.optString("locationId") }
                  ?.let { locationLabel(it, units) } ?: "Localização",
                canManageInventory,
                busy,
                onComplete = { completeInventoryDialog = true },
                onCancel = { cancelInventoryDialog = true },
                onSync = {
                  SyncWorker.schedule(context)
                  refresh++
                  message = "Sincronização agendada. Aguarde a confirmação dos envios."
                },
                onNext = {
                  inventoryId = ""
                  locationId = ""
                  selected = null
                  code = ""
                },
                compact = selected != null,
              )
            }
            if (
              tab == "Inventário" &&
                collecting &&
                currentInventory != null &&
                selected == null &&
                candidates.isEmpty()
            ) {
              InventoryExpectedList(
                currentInventory,
                progress,
                assets,
                canManageInventory,
                busy,
                onMissing = { missingAssetId = it },
              )
              val readings = inventoryOperations.filter { it.assetId.isNotBlank() }.reversed()
              if (readings.isNotEmpty())
                SectionCard(
                  "Lidos neste inventário",
                  "${readings.size} registros neste aparelho · mais recentes primeiro",
                ) {
                  readings.take(5).forEach { op ->
                    Column(Modifier.fillMaxWidth()) {
                      Text(
                        op.label.ifBlank { "Bem registrado" },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      Text(
                        syncStateLabel(op.state),
                        style = MaterialTheme.typography.bodySmall,
                        color =
                          if (op.state in listOf("CONFLICT", "ERROR", "PHOTO_ERROR", "BLOCKED"))
                            MaterialTheme.colorScheme.error
                          else MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                  if (readings.size > 5)
                    TextButton(onClick = { tab = "Pendências" }) { Text("Ver todos em Pendências") }
                }
              else if (progress.remaining.isEmpty())
                EmptyState(
                  "▣",
                  "Nenhum bem lido ainda",
                  "Aponte a câmera para a etiqueta ou digite o patrimônio na barra abaixo.",
                  "Ler etiqueta com a câmera",
                  enabled = !busy,
                ) {
                  keyboard?.hide()
                  scanner = true
                }
            }
            if (selected == null && candidates.isEmpty() && tab == "Identificar")
              EmptyState(
                "▣",
                "Identificar um bem",
                "Leia a etiqueta ou digite o código na barra abaixo para ver patrimônio, unidade, localização e situação, e coletar uma foto.",
                "Ler etiqueta com a câmera",
                enabled = !busy,
              ) {
                keyboard?.hide()
                scanner = true
              }
            if (candidates.isNotEmpty())
              SectionCard(
                "Código compartilhado",
                "${candidates.size} bens correspondem a este código. Confira o patrimônio da etiqueta para escolher; a seleção não registra a conferência.",
              ) {
                candidates.take(20).forEach { candidate ->
                  OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                      selected = candidate
                      candidates = emptyList()
                      message = "Bem selecionado pelo patrimônio. Confira antes de registrar."
                    },
                  ) {
                    Text(
                      "${candidate.optString("patrimony")} · ${candidate.optString("description")}"
                    )
                  }
                }
                if (candidates.size > 20)
                  Text("Há mais resultados. Digite o patrimônio completo para identificar o bem.")
              }
            selected?.let { asset ->
              Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                  Text(
                    if (tab == "Inventário") "Conferir e registrar" else "Dados do ativo",
                    style = MaterialTheme.typography.labelLarge,
                  )
                  Text(asset.getString("description"), style = MaterialTheme.typography.titleLarge)
                  Text(
                    "Patrimônio ${asset.getString("patrimony")} · ${assetStatusLabel(asset.getString("status"))}"
                  )
                  Text(
                    "Unidade: ${units.find { it.optString("id")==asset.optString("unitId") }?.optString("name") ?: "Não vinculada"}"
                  )
                  if (!canCollect(asset.optString("status")))
                    Text("Este status não permite conferência. Solicite revisão no portal.")
                  Text(
                    "Localização: ${locations.find {it.getString("id")==asset.optString("locationId")}?.optString("description")?:"Não definida"}"
                  )
                  if (session.can("inventories.manage") || session.can("photos.upload")) {
                    if (
                      tab == "Inventário" &&
                        session.can("inventories.manage") &&
                        canCollect(asset.optString("status"))
                    ) {
                      val registeredLocation =
                        asset.optString("locationId").takeIf { it.isNotBlank() && it != "null" }
                      val room = locations.find { it.optString("id") == locationId }
                      when {
                        registeredLocation == null ->
                          Text(
                            "Este bem ainda não tem localização registrada. Ao confirmar a conferência, ele passa a constar nesta sala."
                          )
                        registeredLocation != locationId ->
                          Text(
                            "Este bem está registrado em ${locations.find { it.optString("id") == registeredLocation }?.let { locationLabel(it, units) } ?: "outra localização"}. Confirmar a conferência move o cadastro para esta sala; escolha Localização incorreta se ele não deveria estar aqui."
                          )
                      }
                      val assetUnit =
                        asset.optString("unitId").takeIf { it.isNotBlank() && it != "null" }
                      val roomUnit =
                        room?.optString("unitId")?.takeIf { it.isNotBlank() && it != "null" }
                      if (assetUnit != null && roomUnit != null && assetUnit != roomUnit)
                        Text(
                          "Atenção: o bem pertence à unidade ${units.find { it.optString("id") == assetUnit }?.optString("name") ?: "cadastrada"}, mas esta sala é da unidade ${units.find { it.optString("id") == roomUnit }?.optString("name") ?: "cadastrada"}. Confira antes de confirmar.",
                          color = MaterialTheme.colorScheme.error,
                        )
                      if (!session.can("photos.upload"))
                        Text(
                          "Sua conta pode registrar conferências sem foto. Para divergências com foto, solicite a permissão Adicionar fotos."
                        )
                      SelectField(
                        "Resultado",
                        listOf(
                          "" to "Conferência correta / atualizar localização",
                          "WRONG_LOCATION" to "Localização incorreta",
                          "WRONG_LABEL" to "Etiqueta incorreta",
                          "WRONG_ITEM" to "Bem diferente",
                          "DUPLICATE" to "Patrimônio duplicado",
                          "OTHER" to "Outra divergência",
                        ),
                        divergenceType,
                      ) {
                        divergenceType = it
                      }
                      Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = evaluated, onCheckedChange = { evaluated = it })
                        Text("Avaliar condição física", modifier = Modifier.weight(1f))
                      }
                      if (evaluated) {
                        Text("Condição: $condition / 5")
                        Slider(
                          value = condition.toFloat(),
                          onValueChange = { condition = it.toInt() },
                          valueRange = 1f..5f,
                          steps = 3,
                        )
                      }
                      if (divergenceType.isNotBlank()) {
                        OutlinedTextField(
                          found,
                          { found = it.take(255) },
                          label = { Text("Descrição encontrada") },
                          modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                          notes,
                          { notes = it.take(2000) },
                          label = { Text("Observação") },
                          modifier = Modifier.fillMaxWidth(),
                        )
                      }
                    }
                    if (
                      session.can("photos.upload") &&
                        (tab == "Inventário" || canCollect(asset.optString("status")))
                    ) {
                      HorizontalDivider()
                      Text("Foto do bem", style = MaterialTheme.typography.titleMedium)
                      Text(
                        if (tab == "Inventário")
                          "Obrigatória para divergências; opcional na conferência correta."
                        else "Colete uma foto do bem e salve para envio, mesmo sem conexão.",
                        style = MaterialTheme.typography.bodyMedium,
                      )
                      OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        onClick = {
                          val dir = File(context.filesDir, "photos").apply { mkdirs() }
                          val file = File(dir, "${UUID.randomUUID()}.jpg")
                          captureScope =
                            "${session.userId}|${session.apiUrl}|${asset.getString("id")}"
                          takingPhoto = file
                          if (
                            ContextCompat.checkSelfPermission(
                              context,
                              Manifest.permission.CAMERA,
                            ) == PackageManager.PERMISSION_GRANTED
                          )
                            photo.launch(
                              FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.files",
                                file,
                              )
                            )
                          else photoPermission.launch(Manifest.permission.CAMERA)
                        },
                      ) {
                        Text(if (photoPath == null) "Capturar foto" else "Foto registrada")
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
      }
      if (
        logged &&
          (tab == "Identificar" ||
            (tab == "Inventário" && currentInventory != null && currentInventory.has("items")))
      )
        Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
          Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            val asset = selected
            if (asset != null) {
              val canRegister =
                tab == "Inventário" &&
                  session.can("inventories.manage") &&
                  canCollect(asset.optString("status"))
              val canSavePhoto =
                tab == "Identificar" &&
                  session.can("photos.upload") &&
                  canCollect(asset.optString("status"))
              val divergenceReady =
                divergenceType.isBlank() ||
                  (session.can("photos.upload") && found.isNotBlank() && photoPath != null)
              if (canRegister && !divergenceReady)
                Text(
                  "Para registrar a divergência, informe a descrição encontrada e capture uma foto.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              if (canSavePhoto && photoPath == null)
                Text(
                  "Capture a foto no cartão acima para poder salvar.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                  onClick = { resetReading() },
                  enabled = !busy,
                  modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                ) {
                  Text("Nova leitura", maxLines = 1)
                }
                if (canRegister)
                  Button(
                    onClick = { confirmReading(asset) },
                    enabled =
                      collecting &&
                        canManageInventory &&
                        inventories.any {
                          it.optString("id") == inventoryId && it.optString("status") == "OPEN"
                        } &&
                        !busy &&
                        divergenceReady,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                  ) {
                    Text("Confirmar", maxLines = 1)
                  }
                if (canSavePhoto)
                  Button(
                    onClick = { savePhoto(asset) },
                    enabled = !busy && photoPath != null,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                  ) {
                    Text("Salvar foto", maxLines = 1)
                  }
              }
            } else {
              val readingAllowed = tab != "Inventário" || collecting
              val canSearch = code.isNotBlank() && !busy && readingAllowed
              if (!readingAllowed)
                Text(
                  if (completeRequested)
                    "Conclusão solicitada: novas leituras exigem outro inventário."
                  else "Este inventário não aceita novas leituras.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                OutlinedTextField(
                  value = code,
                  onValueChange = {
                    code = it
                    candidates = emptyList()
                  },
                  enabled = !busy && readingAllowed,
                  singleLine = true,
                  placeholder = {
                    Text("Código ou patrimônio", maxLines = 1, overflow = TextOverflow.Ellipsis)
                  },
                  trailingIcon = {
                    IconButton(
                      onClick = {
                        keyboard?.hide()
                        lookup(code)
                      },
                      enabled = canSearch,
                    ) {
                      Icon(Icons.Filled.Search, contentDescription = "Buscar")
                    }
                  },
                  keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                  keyboardActions =
                    KeyboardActions(
                      onSearch = {
                        if (canSearch) {
                          keyboard?.hide()
                          lookup(code)
                        }
                      }
                    ),
                  modifier = Modifier.weight(1f),
                )
                Button(
                  onClick = {
                    keyboard?.hide()
                    scanner = true
                  },
                  enabled = !busy && readingAllowed,
                  modifier = Modifier.height(56.dp),
                  contentPadding = PaddingValues(horizontal = 18.dp),
                ) {
                  Text("Câmera")
                }
              }
            }
          }
        }
    }
  }
}

/** Estado vazio centralizado no espaço livre da tela (requer coluna com altura mínima). */
@Composable
fun ColumnScope.EmptyState(
  symbol: String,
  title: String,
  text: String,
  action: String? = null,
  enabled: Boolean = true,
  onAction: () -> Unit = {},
) {
  Column(
    Modifier.fillMaxWidth().weight(1f).padding(vertical = 24.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Surface(
      shape = CircleShape,
      color = MaterialTheme.colorScheme.primaryContainer,
      modifier = Modifier.size(80.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Text(
          symbol,
          style = MaterialTheme.typography.headlineLarge,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
      }
    }
    Spacer(Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(6.dp))
    Text(
      text,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      modifier = Modifier.widthIn(max = 320.dp),
    )
    if (action != null) {
      Spacer(Modifier.height(20.dp))
      Button(onClick = onAction, enabled = enabled, modifier = Modifier.heightIn(min = 52.dp)) {
        Text(action)
      }
    }
  }
}

@Composable
fun BaseStatusRow(count: Int, lastRefresh: String, busy: Boolean, onRefresh: () -> Unit) {
  Surface(
    color =
      if (lastRefresh.isBlank()) MaterialTheme.colorScheme.errorContainer
      else MaterialTheme.colorScheme.surfaceVariant,
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      Modifier.padding(start = 14.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        if (lastRefresh.isBlank()) "Base local ainda não atualizada"
        else "$count bens · base de ${localDateTime(lastRefresh)}",
        style = MaterialTheme.typography.bodySmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      TextButton(onClick = onRefresh, enabled = !busy) { Text("Atualizar") }
    }
  }
}

@Composable
fun SelectField(
  label: String,
  options: List<Pair<String, String>>,
  value: String,
  onChange: (String) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Box {
      OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
        Text(
          options.find { it.first == value }?.second
            ?: if (options.isEmpty()) "Nenhuma opção disponível" else "Selecione"
        )
      }
      DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        options.forEach { (key, text) ->
          DropdownMenuItem(
            text = { Text(text) },
            onClick = {
              onChange(key)
              expanded = false
            },
          )
        }
      }
    }
  }
}
