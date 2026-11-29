package bau.openapi

import com.fasterxml.jackson.databind.JsonNode

internal data class Parameter(val schema: JsonNode, val required: Boolean)

internal data class Operation(
    val method: String, val path: String, val base: String,
    val parameters: Map<String, Parameter>, val bodySchema: JsonNode, val bodyRequired: Boolean,
    val statuses: Set<String>, val responseSchemas: Map<String, JsonNode>
)
