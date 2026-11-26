package br.edu.fatec.patrimonio

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import org.json.JSONObject

/**
 * Erro devolvido pela API. `message` é o texto para o usuário e `details`, o texto técnico (código
 * do erro, exceção, endereço) exibido no botão "Detalhes".
 */
class ApiFailure private constructor(val status: Int, val response: String, parsed: FriendlyError) :
  Exception(parsed.message) {
  constructor(
    status: Int,
    response: String,
  ) : this(status, response, parseApiError(status, response))

  val details: String = parsed.details
  /** Código curto (ex.: E-1A2B3C4D) para localizar o caso no log do servidor. */
  val requestId: String =
    try {
      JSONObject(response).optString("requestId")
    } catch (_: Exception) {
      ""
    }
}

class Api(session: Session, serverUrl: String = session.apiUrl) {
  private val baseUrl = normalizeApiUrl(serverUrl)
  private val token = session.token

  fun request(path: String, body: JSONObject? = null): String {
    val conn = URL("${baseUrl}/$path").openConnection() as HttpURLConnection
    try {
      conn.instanceFollowRedirects = false
      conn.connectTimeout = 15000
      conn.readTimeout = 20000
      if (path != "health" && token.isNotBlank())
        conn.setRequestProperty("Authorization", "Bearer ${token}")
      if (body != null) {
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
      }
      val code = conn.responseCode
      val text =
        (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use {
          it.readText()
        } ?: ""
      if (code !in 200..299) throw ApiFailure(code, text)
      return text
    } finally {
      conn.disconnect()
    }
  }

  fun photo(assetId: String, file: File, eventId: String? = null, uploadId: String? = null) {
    val boundary = UUID.randomUUID().toString()
    val conn =
      URL(
          "${baseUrl}/assets/$assetId/photos?${eventId?.let { "&eventId=$it" } ?: ""}${uploadId?.let { "&uploadId=$it" } ?: ""}"
        )
        .openConnection() as HttpURLConnection
    try {
      conn.instanceFollowRedirects = false
      conn.connectTimeout = 15000
      conn.readTimeout = 30000
      conn.requestMethod = "POST"
      conn.doOutput = true
      conn.setRequestProperty("Authorization", "Bearer ${token}")
      conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
      val header =
        "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"foto.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n"
          .toByteArray()
      val trailer = "\r\n--$boundary--\r\n".toByteArray()
      conn.setFixedLengthStreamingMode(header.size.toLong() + file.length() + trailer.size)
      conn.outputStream.use { out ->
        out.write(header)
        file.inputStream().use { it.copyTo(out) }
        out.write(trailer)
      }
      if (conn.responseCode !in 200..299)
        throw ApiFailure(
          conn.responseCode,
          conn.errorStream?.bufferedReader()?.use { it.readText() } ?: "",
        )
    } finally {
      conn.disconnect()
    }
  }
}
