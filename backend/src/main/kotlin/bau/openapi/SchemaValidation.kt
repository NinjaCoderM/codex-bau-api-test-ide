package bau.openapi

import bau.string
import com.fasterxml.jackson.databind.JsonNode

internal fun schemaProblem(value: JsonNode, schema: JsonNode): String? {
    val types = schema.path("type").let { if (it.isArray) it.map(JsonNode::asText) else listOf(it.asText()) }
    val typeOk = types.any { type ->
        when (type) {
            "string" -> value.isTextual
            "number" -> value.isNumber
            "integer" -> value.isIntegralNumber
            "boolean" -> value.isBoolean
            "null" -> value.isNull
            "object" -> value.isObject
            "array" -> value.isArray
            else -> true
        }
    }
    return when {
        !typeOk -> "Erwarteter Typ: ${types.joinToString(" oder ")}."
        schema.has("enum") && schema.path("enum").none { it == value } -> "Zulässige Werte: ${schema.path("enum").joinToString()}."
        schema.has("const") && schema.path("const") != value -> "Erwarteter Wert: ${schema.path("const")}."
        value.isTextual && value.asText().length < schema.path("minLength").asInt() -> "Der Text ist zu kurz."
        value.isTextual && schema.string("format") == "uuid" &&
            !Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(value.asText()) -> "Eine UUID wird erwartet."
        value.isNumber && schema.has("minimum") && value.decimalValue() < schema.path("minimum").decimalValue() -> "Der Wert ist zu klein."
        else -> null
    }
}
