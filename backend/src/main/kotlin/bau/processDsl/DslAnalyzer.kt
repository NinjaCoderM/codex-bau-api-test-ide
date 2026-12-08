package bau.processDsl

import bau.openapi.schemaProblem
import bau.property
import bau.registry.Action
import bau.registry.Project
import bau.registry.Step
import bau.string
import bau.workflow.buildRequest
import com.fasterxml.jackson.databind.JsonNode

internal class DslAnalyzer {
    fun dsl2TestCases(project: Project, text: String): ParsedDSL {
        val parsed = DslParser(text).parse()
        if (parsed.errors.isNotEmpty()) return parsed
        val problems = mutableListOf<DslError>()
        val cache = mutableMapOf<String, JsonNode?>()
        fun inspect(command: Command, variables: Set<String>) {
            fun error(code: String, message: String, range: SourceRange = command.line.range()) {
                problems.add(DslError(code, message, range))
            }
            val action = project.actions[command.name]
            if (action == null) {
                error("UNKNOWN_ACTION", "Unbekannte Aktion: ${command.name}.")
                return
            }
            val missing = action.parameters.filter { (name, param) -> param.required && name !in command.args }.keys
            for (name in missing) error("MISSING_PARAMETER", "Parameter $name fehlt.")
            for ((name, arg) in command.args) {
                val parameter = action.parameters[name]
                if (parameter == null) {
                    error("UNKNOWN_PARAMETER", "Unbekannter Parameter: $name.", arg.range)
                    continue
                }
                val references = if (arg.value.isTextual) variable.findAll(arg.value.asText()).toList() else emptyList()
                for (ref in references) if (ref.groupValues[1] !in variables) {
                    error("UNKNOWN_VARIABLE", "Variable ${ref.groupValues[1]} ist hier nicht sichtbar.", arg.range)
                }
                if (references.isEmpty()) schemaProblem(arg.value, parameter.schema)?.let { error("PARAMETER_TYPE", "$name: $it", arg.range) }
                if (name == action.exportParameter && !identifier.matches(arg.value.asText())) {
                    error("VARIABLE_NAME", "Ein gültiger Variablenname wird benötigt.", arg.range)
                }
            }
            for (step in action.steps) {
                val provided = step.inputs.filter { (target, source) ->
                    target.startsWith("body.") && (!source.startsWith("dsl.") || source.removePrefix("dsl.") in command.args)
                }.keys.map { it.removePrefix("body.") }.toSet() + action.dynamic[step].orEmpty().keys.filter { it in command.args }
                if (provided.size < step.operation.bodySchema.path("minProperties").asInt()) {
                    error("EMPTY_BODY", "Mindestens ein Änderungsfeld ist erforderlich.")
                }
            }
            for ((target, fields) in action.dynamic) {
                val supplied = fields.keys.filter { it in command.args }
                if (supplied.isEmpty()) continue
                val permitted = permissions(action, target, command.args, cache) ?: continue
                if (permitted.isMissingNode) {
                    error("PERMISSIONS_UNAVAILABLE", "Berechtigungen konnten nicht abgefragt werden.")
                    continue
                }
                val requiredFlag = target.fields.string("permission")
                for (name in supplied) if (!permitted.path(name).path(requiredFlag).asBoolean()) {
                    error("FIELD_FORBIDDEN", "Schreibrecht für $name fehlt.", command.args.getValue(name).range)
                }
            }
            val expected = command.assertions["status"]
            val status = expected?.value?.asInt() ?: action.response.status
            if (expected != null && (!expected.value.isIntegralNumber || expected.value.asText() !in action.response.operation.statuses)) {
                error("INVALID_STATUS", "HTTP-Status ist für diese Operation nicht dokumentiert.", expected.range)
            }
            val response = action.response.operation.responseSchemas[status.toString()]
            for ((name, arg) in command.assertions.filterKeys { it != "status" }) {
                val references = if (arg.value.isTextual) variable.findAll(arg.value.asText()).toList() else emptyList()
                for (reference in references) if (reference.groupValues[1] !in variables) {
                    error("UNKNOWN_VARIABLE", "Variable ${reference.groupValues[1]} ist hier nicht sichtbar.", arg.range)
                }
                val field = property(response?.path("properties"), name)
                if (field == null && response?.path("additionalProperties")?.asBoolean(true) == false) {
                    error("ASSERTION_FIELD", "Unbekanntes Antwortfeld: $name.", arg.range)
                }
            }
            val export = action.exportParameter?.let { command.args[it]?.value?.asText() }
            command.children.forEach { inspect(it, if (export == null) variables else variables + export) }
        }
        for (test in parsed.tests) test.actions.forEach { inspect(it, emptySet()) }
        return parsed.copy(errors = problems)
    }

    fun permissions(action: Action, target: Step, args: Map<String, Argument>, cache: MutableMap<String, JsonNode?>): JsonNode? {
        val step = action.steps.single { it.id == target.fields.string("response") }
        if (step.inputs.values.any { source ->
            source.startsWith("dsl.") && (args[source.removePrefix("dsl.")] == null ||
                variable.containsMatchIn(args.getValue(source.removePrefix("dsl.")).value.asText()))
        }) return null
        val unavailable = com.fasterxml.jackson.databind.node.MissingNode.getInstance()
        return try {
            val request = buildRequest(step, action, args.mapValues { it.value.value }, emptyMap(), emptyMap())
            val body = cache.getOrPut(request.url) {
                request.send().takeIf { it.status == step.status }?.body
            }
            property(body, target.fields.string("property"))?.takeIf { it.isObject } ?: unavailable
        } catch (_: Exception) {
            unavailable
        }
    }
}
