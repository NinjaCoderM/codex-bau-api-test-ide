package bau.http

import bau.json
import com.fasterxml.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

internal data class WireResponse(val status: Int, val body: JsonNode?, val headers: java.net.http.HttpHeaders)
internal val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build()

internal fun exchange(method: String, url: String, headers: Map<String, String>, body: JsonNode?): WireResponse {
    val request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
    headers.forEach(request::header)
    val publisher = if (body == null) HttpRequest.BodyPublishers.noBody() else {
        if (headers.keys.none { it.equals("Content-Type", true) }) request.header("Content-Type", "application/json")
        HttpRequest.BodyPublishers.ofString(body.toString())
    }
    val response = http.send(request.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString())
    val raw = response.body()
    val result = if (raw.isEmpty()) null else runCatching { json.readTree(raw) }.getOrElse { json.nodeFactory.textNode(raw) }
    return WireResponse(response.statusCode(), result, response.headers())
}

internal fun encode(value: String) = java.net.URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
