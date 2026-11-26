package br.edu.fatec.patrimonio

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URISyntaxException
import java.net.UnknownHostException
import java.time.Instant
import javax.net.ssl.SSLException
import org.json.JSONException

/** Mensagem para o usuário e, separado, o texto técnico do botão "Detalhes". */
data class FriendlyError(val message: String, val details: String)

private fun fallbackForStatus(status: Int): String =
  when (status) {
    401 -> "Sua sessão expirou ou foi encerrada. Entre novamente com sua conta."
    403 ->
      "Sua conta não tem permissão para esta ação. Peça ao administrador para liberar o acesso."
    404 ->
      "O endereço informado respondeu, mas não parece ser a API do sistema. Confira se termina em /api (ex.: http://IP_DO_PC:8080/api)."
    413 -> "O arquivo enviado é grande demais para o servidor. Tire a foto novamente."
    429 -> "Muitas tentativas seguidas. Aguarde um minuto e tente novamente."
    502,
    503,
    504 ->
      "O servidor do sistema está reiniciando ou indisponível. Aguarde alguns instantes e tente novamente."
    in 500..599 ->
      "O servidor encontrou um erro inesperado. Tente novamente; se continuar, mostre os detalhes ao responsável pelo sistema."
    else -> "O servidor devolveu uma resposta inesperada (código $status). Tente novamente."
  }

/** Monta os dados vindos do corpo de erro padronizado da API. */
internal fun parseApiError(status: Int, response: String): FriendlyError {
  val json =
    try {
      org.json.JSONObject(response)
    } catch (_: Exception) {
      null
    }
  val serverMessage = json?.optString("message").orEmpty()
  val message = serverMessage.ifBlank { fallbackForStatus(status) }
  val lines = mutableListOf<String>()
  json?.optString("requestId")?.takeIf { it.isNotBlank() }?.let { lines += "Código do erro: $it" }
  lines += "Status HTTP: $status"
  json?.optString("code")?.takeIf { it.isNotBlank() }?.let { lines += "Código interno: $it" }
  val details = json?.optJSONObject("details")
  if (details != null) {
    details.optString("timestamp").takeIf { it.isNotBlank() }?.let { lines += "Data/hora: $it" }
    val method = details.optString("method")
    val path = details.optString("path")
    if (path.isNotBlank()) lines += "Endereço: $method $path"
    details.optString("exception").takeIf { it.isNotBlank() }?.let { lines += "Exceção: $it" }
    details
      .optString("technicalMessage")
      .takeIf { it.isNotBlank() }
      ?.let { lines += "Mensagem técnica: $it" }
    details.optJSONObject("database")?.let { lines += "Banco de dados: $it" }
  }
  json?.optJSONArray("fields")?.let { fields ->
    if (fields.length() > 0) {
      lines += "Campos com problema:"
      for (i in 0 until fields.length()) {
        val f = fields.optJSONObject(i) ?: continue
        lines += "  ${f.optString("field")}: ${f.optString("problem")}"
      }
    }
  }
  if (json == null)
    lines +=
      "Resposta não está no formato da API (${response.take(120).replace(Regex("\\s+"), " ")})"
  return FriendlyError(message, lines.joinToString("\n"))
}

private fun technical(e: Throwable, extra: String = ""): String =
  buildString {
      appendLine("Data/hora: ${Instant.now()}")
      appendLine("Exceção: ${e.javaClass.name}")
      e.message?.takeIf { it.isNotBlank() }?.let { appendLine("Mensagem técnica: $it") }
      e.cause?.let { appendLine("Causa: ${it.javaClass.simpleName}: ${it.message.orEmpty()}") }
      if (extra.isNotBlank()) appendLine(extra)
      e.stackTrace.take(6).forEach { appendLine("  em $it") }
    }
    .trimEnd()

/** Converte qualquer falha em um texto claro para quem está usando o aplicativo. */
fun friendlyError(e: Throwable, fallback: String = ""): FriendlyError =
  when (e) {
    is ApiFailure -> FriendlyError(e.message.orEmpty(), e.details)
    is UnknownHostException ->
      FriendlyError(
        "O endereço do servidor não foi encontrado. Confira o endereço da API e se o celular está conectado ao Wi‑Fi da unidade.",
        technical(e),
      )
    is ConnectException,
    is NoRouteToHostException ->
      FriendlyError(
        "O celular não conseguiu se conectar ao servidor. Verifique se está no mesmo Wi‑Fi do computador do sistema, se o endereço da API está correto e se o servidor está ligado. Os registros locais foram preservados.",
        technical(e),
      )
    is SocketTimeoutException ->
      FriendlyError(
        "O servidor demorou demais para responder. A rede pode estar lenta ou o servidor ocupado; tente novamente em instantes. Os registros locais foram preservados.",
        technical(e),
      )
    is SSLException ->
      FriendlyError(
        "Não foi possível estabelecer uma conexão segura com o servidor (certificado HTTPS inválido ou não confiável). Confira o endereço da API ou use http:// na rede local.",
        technical(e),
      )
    is URISyntaxException ->
      FriendlyError(
        "O endereço da API está escrito de forma inválida (há espaços ou caracteres não permitidos). Use, por exemplo, http://192.168.0.10:8080/api.",
        technical(e),
      )
    is JSONException ->
      FriendlyError(
        "O servidor respondeu em um formato que o aplicativo não reconhece. O aplicativo ou o servidor podem estar em versões diferentes; atualize o aplicativo.",
        technical(e),
      )
    is IOException ->
      FriendlyError(
        "A comunicação com o servidor foi interrompida. Verifique a conexão e tente novamente. Os registros locais foram preservados.",
        technical(e),
      )
    is SecurityException ->
      FriendlyError(
        "O aplicativo não tem a permissão necessária do Android para esta ação. Libere a permissão nas configurações do aparelho.",
        technical(e),
      )
    // require()/error() do próprio aplicativo já trazem texto pensado para o usuário.
    is IllegalArgumentException,
    is IllegalStateException ->
      FriendlyError(
        e.message?.takeIf { it.isNotBlank() }
          ?: fallback.ifBlank { "Não foi possível concluir a operação." },
        technical(e),
      )
    else ->
      FriendlyError(
        fallback.ifBlank {
          "Ocorreu um erro inesperado no aplicativo. Tente novamente; se continuar, mostre os detalhes ao responsável pelo sistema."
        },
        technical(e),
      )
  }
