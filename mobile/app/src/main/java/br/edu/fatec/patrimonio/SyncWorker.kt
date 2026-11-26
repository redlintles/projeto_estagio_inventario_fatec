package br.edu.fatec.patrimonio

import android.content.Context
import androidx.work.*
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Leitura e foto têm etapas persistidas e identificadores estáveis em todos os reenvios. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result =
    withContext(Dispatchers.IO) {
      val session = Session(applicationContext)
      if (session.token.isBlank()) return@withContext Result.success()
      val owner = session.userId
      val server = session.apiUrl
      val token = session.token
      val store = LocalStore(applicationContext, server, owner)
      val api = Api(session)
      var retry = false
      try {
        for (op in
          store.operations(owner, activeOnly = true).sortedBy {
            if (JSONObject(it.payload).optString("_action") == "CANCEL") 0 else 1
          }) {
          // Outra tentativa pode ter sido arquivada após a confirmação do cancelamento.
          if (store.operations(owner).find { it.id == op.id }?.state == "DISCARDED") continue
          if (session.userId != owner || session.apiUrl != server || session.token != token)
            return@withContext Result.success()
          var photoStage = op.state == "PHOTO_PENDING"
          var eventId = op.eventId
          try {
            val action = JSONObject(op.payload).optString("_action")
            if (action.isNotBlank()) {
              if (
                action == "COMPLETE" &&
                  store.operations(owner).any {
                    it.inventoryId == op.inventoryId &&
                      it.id != op.id &&
                      it.state !in listOf("SYNCED", "DISCARDED")
                  }
              ) {
                store.state(
                  op.id,
                  "PENDING",
                  "Aguardando o envio das conferências e fotos deste inventário.",
                )
                retry =
                  retry ||
                    store.operations(owner).any {
                      it.inventoryId == op.inventoryId &&
                        it.id != op.id &&
                        it.state in listOf("PENDING", "PHOTO_PENDING")
                    }
                continue
              }
              val result =
                JSONObject(
                  api.request(
                    "inventories/${op.inventoryId}/${if (action == "CANCEL") "cancel" else "complete"}",
                    JSONObject(),
                  )
                )
              store.state(op.id, "SYNCED")
              if (action == "CANCEL") store.archiveCancelledReadings(owner, op.inventoryId)
              synchronized(LocalStore::class.java) {
                val updated =
                  store.snapshot("inventories").objects().map { cached ->
                    if (cached.optString("id") == op.inventoryId) {
                      cached
                        .put("status", result.getString("status"))
                        .put("finishedAt", result.optString("finishedAt"))
                    } else cached
                  }
                store.cache("inventories", org.json.JSONArray(updated))
              }
              continue
            }
            // Um cancelamento pendente impede enviar novas leituras dessa sessão.
            if (
              store.operations(owner).any {
                it.inventoryId == op.inventoryId &&
                  JSONObject(it.payload).optString("_action") == "CANCEL" &&
                  it.state != "DISCARDED"
              } && op.state != "PHOTO_PENDING"
            )
              continue
            if (!photoStage) {
              val result =
                JSONObject(
                  api.request(
                    "sync",
                    JSONObject()
                      .put("operationId", op.id)
                      .put("inventoryId", op.inventoryId)
                      .put("input", JSONObject(op.payload)),
                  )
                )
              eventId = result.optString("divergenceId").takeIf { it.isNotBlank() && it != "null" }
              photoStage = op.photo != null
              store.state(op.id, if (photoStage) "PHOTO_PENDING" else "SYNCED", eventId = eventId)
              val incoming = result.getJSONObject("asset")
              synchronized(LocalStore::class.java) {
                val assets =
                  store.snapshot("assets").objects().map {
                    if (
                      it.optString("id") == op.assetId &&
                        incoming.optInt("version") >= it.optInt("version")
                    )
                      incoming
                    else it
                  }
                store.cache("assets", org.json.JSONArray(assets))
              }
            }
            if (photoStage) {
              if (session.userId != owner || session.apiUrl != server || session.token != token)
                return@withContext Result.success()
              val file = op.photo?.let { File(it) }
              if (file == null || !file.isFile) {
                store.state(
                  op.id,
                  "PHOTO_ERROR",
                  "O registro foi preservado, mas o arquivo de foto não está disponível. Revise no portal.",
                  eventId,
                )
                continue
              }
              api.photo(op.assetId, file, eventId, op.id)
              store.state(op.id, "SYNCED")
              file.delete()
            }
          } catch (e: ApiFailure) {
            val decision = syncDecision(e.status)
            if (decision == SyncDecision.LOGIN) {
              store.state(
                op.id,
                if (photoStage) "PHOTO_PENDING" else "PENDING",
                "Sessão expirada ou acesso alterado. Entre novamente com a mesma conta.",
                eventId,
              )
              return@withContext Result.success()
            }
            if (decision == SyncDecision.RETRY) {
              store.state(
                op.id,
                if (photoStage) "PHOTO_PENDING" else "PENDING",
                withCode(
                  e,
                  "O servidor está temporariamente indisponível; o envio será tentado de novo automaticamente.",
                ),
                eventId,
              )
              retry = true
            } else
              store.state(
                op.id,
                failureState(photoStage, decision),
                if (decision == SyncDecision.BLOCKED)
                  withCode(
                    e,
                    "Sua conta não tem permissão para enviar este registro. Peça ao administrador para liberar a tarefa necessária.",
                  )
                else withCode(e, "O servidor recusou este registro. Revise os dados no portal."),
                eventId,
              )
          } catch (e: java.io.IOException) {
            store.state(
              op.id,
              if (photoStage) "PHOTO_PENDING" else "PENDING",
              "Sem comunicação com o servidor. O envio foi preservado e será tentado de novo automaticamente quando houver conexão.",
              eventId,
            )
            retry = true
          }
          if (retry) break
        }
        if (retry) Result.retry() else Result.success()
      } catch (_: Exception) {
        Result.retry()
      } finally {
        store.close()
      }
    }

  companion object {
    fun schedule(context: Context) {
      val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
      val manager = WorkManager.getInstance(context)
      manager.enqueueUniqueWork(
        "sync-now",
        ExistingWorkPolicy.KEEP,
        OneTimeWorkRequestBuilder<SyncWorker>()
          .setConstraints(constraints)
          .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
          .build(),
      )
      manager.enqueueUniquePeriodicWork(
        "sync-periodic",
        ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
          .setConstraints(constraints)
          .build(),
      )
    }
  }
}

/** Mensagem da API com o código do erro, para o suporte localizar o caso no log. */
private fun withCode(e: ApiFailure, fallback: String): String {
  val text = e.message?.takeIf { it.isNotBlank() } ?: fallback
  return if (e.requestId.isBlank()) text else "$text (código ${e.requestId})"
}
