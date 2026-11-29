package bau.openapi

import bau.fieldsMap
import bau.json
import bau.string
import com.fasterxml.jackson.databind.JsonNode

internal class OpenApiOperationExtractor {
    fun extract(api: JsonNode, baseOverride: String? = null): Map<String, Operation> {
        require(api.string("openapi").startsWith("3.1.")) { "OpenAPI 3.1 erwartet." }
        val methods = setOf("get", "post", "put", "patch", "delete", "head", "options", "trace")
        val result = linkedMapOf<String, Operation>()
        for ((path, item) in api.path("paths").fieldsMap()) {
            for ((method, raw) in item.fieldsMap().filterKeys { it in methods }) {
                val id = raw.string("operationId")
                if (id.isBlank()) continue
                val parameters = linkedMapOf<String, Parameter>()
                for (parameter in (item.path("parameters").toList() + raw.path("parameters").toList())) {
                    val resolved = dereference(parameter, api)
                    parameters["${resolved.string("in")}.${resolved.string("name")}"] =
                        Parameter(resolved.path("schema"), resolved.path("required").asBoolean())
                }
                val request = dereference(raw.path("requestBody"), api)
                val body = request.at("/content/application~1json/schema")
                val required = body.path("required").map { it.asText() }.toSet()
                for ((name, schema) in body.path("properties").fieldsMap()) {
                    parameters["body.$name"] = Parameter(schema, name in required)
                }
                val responses = raw.path("responses").fieldsMap().mapValues { (_, response) ->
                    dereference(response, api).at("/content/application~1json/schema")
                }
                val base = baseOverride ?: sequenceOf(raw, item, api).map { it.path("servers").path(0).string("url") }
                    .firstOrNull { it.isNotBlank() } ?: error("Server-URL für $id fehlt.")
                require(result.putIfAbsent(id, Operation(method.uppercase(), path, base.trimEnd('/'), parameters,
                    body, request.path("required").asBoolean(), responses.keys, responses)) == null) { "Doppelte operationId: $id" }
            }
        }
        return result
    }

    private fun dereference(node: JsonNode, root: JsonNode, seen: Set<String> = emptySet()): JsonNode {
        val reference = node.string("\$ref")
        if (reference.isNotEmpty()) {
            require(reference.startsWith("#/")) { "Nur lokale Referenzen werden unterstützt: $reference" }
            require(reference !in seen) { "Zyklische Referenz: $reference" }
            val next = root.at(reference.drop(1))
            require(!next.isMissingNode) { "Unbekannte Referenz: $reference" }
            return dereference(next, root, seen + reference)
        }
        if (node.isObject) return json.createObjectNode().apply {
            node.fieldsMap().forEach { (name, value) -> set<JsonNode>(name, dereference(value, root, seen)) }
        }
        if (node.isArray) return json.createArrayNode().apply { node.forEach { add(dereference(it, root, seen)) } }
        return node
    }
}
