package bau.workflow

import bau.http.encode
import bau.http.exchange
import bau.json
import bau.openapi.schemaProblem
import bau.registry.Action
import bau.registry.Step
import com.fasterxml.jackson.databind.JsonNode

internal data class RequestData(val method: String, val url: String, val headers: Map<String, String>, val body: JsonNode?) {
    fun send() = exchange(method, url, headers, body)
    fun log() = buildMap<String, Any> {
        put("method", method)
        put("url", url)
        headers.entries.firstOrNull { it.key.equals("X-Role", true) }?.let { put("role", it.value) }
        body?.let { put("body", it) }
    }
}

internal fun buildRequest(step: Step, action: Action, args: Map<String, JsonNode>, output: Map<String, JsonNode>, scope: Map<String, JsonNode>): RequestData {
    var path = step.operation.path
    val query = mutableListOf<String>()
    val headers = linkedMapOf<String, String>()
    val body = json.createObjectNode()
    for ((target, source) in step.inputs) {
        val key = source.substringAfter('.')
        val value = when (source.substringBefore('.')) {
            "dsl" -> args[key]
            "output" -> output[key]
            "context" -> scope[key]
            "literal" -> runCatching { json.readTree(key) }.getOrElse { json.nodeFactory.textNode(key) }
            else -> null
        }
        val parameter = step.operation.parameters.getValue(target)
        if (value == null) {
            require(!parameter.required) { "Eingabe für $target fehlt." }
            continue
        }
        require(schemaProblem(value, parameter.schema) == null) { "Ungültiger Wert für $target." }
        val name = target.substringAfter('.')
        when (target.substringBefore('.')) {
            "path" -> path = path.replace("{$name}", encode(value.asText()))
            "query" -> query.add("${encode(name)}=${encode(value.asText())}")
            "header" -> headers[name] = value.asText()
            "body" -> body.set<JsonNode>(name, value)
        }
    }
    for ((name, schema) in action.dynamic[step].orEmpty()) {
        val value = args[name] ?: continue
        require(schemaProblem(value, schema) == null) { "Ungültiger Wert für body.$name." }
        body.set<JsonNode>(name, value)
    }
    require(step.operation.bodySchema.path("required").all { body.has(it.asText()) }) { "Pflichtfeld im Request-Body fehlt." }
    require(body.size() >= step.operation.bodySchema.path("minProperties").asInt()) { "Zu wenige Felder im Request-Body." }
    val url = step.operation.base + path + if (query.isEmpty()) "" else query.joinToString("&", "?")
    return RequestData(step.operation.method, url, headers, body.takeUnless { it.isEmpty && !step.operation.bodyRequired })
}
