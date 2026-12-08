package bau.service

import bau.fieldsMap
import bau.http.WireResponse
import bau.json
import bau.processDsl.Command
import bau.processDsl.DslAnalyzer
import bau.processDsl.DslError
import bau.processDsl.variable
import bau.property
import bau.registry.Action
import bau.registry.Project
import bau.registry.Step
import bau.string
import bau.workflow.RequestData
import bau.workflow.buildRequest
import com.fasterxml.jackson.databind.JsonNode

private fun elapsed(start: Long) = (System.nanoTime() - start) / 1_000_000
private fun JsonNode?.display() = this?.toString() ?: "(Feld fehlt)"

internal class DslRunner(private val dslAnalyzer: DslAnalyzer) {
    fun run(project: Project, text: String): Map<String, Any> {
        val start = System.nanoTime()
        val (testMap, dslError) = dslAnalyzer.dsl2TestCases(project, text)
        if (dslError.isNotEmpty()) return mapOf(
            "status" to "INVALID", "dslErrors" to dslError, "tests" to emptyList<Any>(), "durationMs" to elapsed(start)
        )
        val tests = testMap.map { test ->
            val actions = runDslBlock(project, test.actions, emptyMap())
            buildMap<String, Any> {
                put("name", test.name)
                test.testRailID?.let { put("testRailID", it) }
                put("status", if (actions.all(::passed)) "PASSED" else "FAILED")
                put("actions", actions)
            }
        }
        return mapOf("status" to if (tests.all { it["status"] == "PASSED" }) "PASSED" else "FAILED",
            "dslErrors" to emptyList<DslError>(), "tests" to tests, "durationMs" to elapsed(start))
    }

    private fun checkPermission(step: Step, action: Action, answers: Map<String, WireResponse>, args: Map<String, JsonNode>): String? {
        val own = answers.getValue(step.id)
        for (rule in step.checks) {
            val property = rule.string("property")
            val flag = rule.string("permission")
            when (rule.string("type")) {
                "operationAllowed" -> {
                    val required = rule.string("contains")
                    if (property(own.body, property)?.any { it.asText() == required } != true) {
                        return "Operationsrecht $required fehlt."
                    }
                }
                "requestFieldsAllowed" -> {
                    val target = action.steps.single { it.id == rule.string("request") }
                    val fields = action.dynamic[target].orEmpty().keys.filter { it in args } +
                        target.inputs.filter { (key, source) -> key.startsWith("body.") &&
                            (!source.startsWith("dsl.") || source.removePrefix("dsl.") in args) }.keys.map { it.removePrefix("body.") }
                    val rights = property(own.body, property)
                    val denied = fields.firstOrNull { rights?.path(it)?.path(flag)?.asBoolean() != true }
                    if (denied != null) return "Schreibrecht für $denied fehlt."
                }
                "responseFieldsAllowed" -> {
                    if (own.status != rule.path("status").asInt()) continue
                    val rights = property(answers[rule.string("permissionsResponse")]?.body, property)
                    if (rights?.isObject != true) return "Die Berechtigungsantwort enthält keine Feldrechte."
                    val forbidden = rights.fieldsMap().entries.firstOrNull { (name, permission) ->
                        !permission.path(flag).asBoolean() && own.body?.has(name) == true
                    }
                    if (forbidden != null) return "Das Feld ${forbidden.key} ist ohne Leserecht sichtbar."
                }
            }
        }
        return null
    }

    private fun interpolate(value: JsonNode, scope: Map<String, JsonNode>): JsonNode {
        if (!value.isTextual) return value
        val text = value.asText()
        variable.matchEntire(text)?.let { return scope.getValue(it.groupValues[1]) }
        return json.nodeFactory.textNode(variable.replace(text) { scope.getValue(it.groupValues[1]).asText() })
    }

    private fun runDslBlock(project: Project, commands: List<Command>, scope: Map<String, JsonNode>): List<Map<String, Any>> {
        var blocked = false
        return commands.map { command ->
            val action = project.actions.getValue(command.name)
            if (blocked) return@map skipped(project, command)
            val args = command.args.mapValues { interpolate(it.value.value, scope) }
            val outputs = linkedMapOf<String, JsonNode>()
            val answers = linkedMapOf<String, WireResponse>()
            var failure: String? = null
            val steps = action.steps.map stepLoop@{ step ->
                if (failure != null) return@stepLoop stepResult(step, "SKIPPED")
                val started = System.nanoTime()
                var request: RequestData? = null
                var reply: WireResponse? = null
                try {
                    request = buildRequest(step, action, args, outputs, scope)
                    reply = request.send()
                    answers[step.id] = reply
                    val expected = if (step == action.response && step.config.path("statusFromAssertion").asBoolean()) {
                        command.assertions["status"]?.value?.asInt() ?: step.status
                    } else step.status
                    failure = if (reply.status == expected) checkPermission(step, action, answers, args)
                    else "HTTP $expected erwartet, HTTP ${reply.status} erhalten."
                    if (failure == null) {
                        for ((name, source) in step.config.path("outputs").fieldsMap()) {
                            var value = if (source.has("header")) reply.headers.firstValue(source.string("header"))
                                .map { json.nodeFactory.textNode(it) }.orElse(null)
                            else property(reply.body, source.string("json"))
                            if (value != null && source.string("transform") == "uuidPathSegment") {
                                value = value.asText().split('/').firstOrNull { runCatching { java.util.UUID.fromString(it) }.isSuccess }
                                    ?.let { json.nodeFactory.textNode(it) }
                            }
                            if (value == null) { failure = "Ausgabe $name fehlt."; break }
                            outputs[name] = value
                        }
                    }
                } catch (error: Exception) {
                    failure = error.message ?: "HTTP-Aufruf fehlgeschlagen."
                }
                stepResult(step, if (failure == null) "PASSED" else "FAILED", failure, request, reply, elapsed(started))
            }
            if (failure == null) {
                val reply = answers.getValue(action.response.id)
                for ((field, expected) in command.assertions) {
                    val actual = if (field == "status") json.nodeFactory.numberNode(reply.status) else property(reply.body, field)
                    val value = interpolate(expected.value, scope)
                    if (actual != value) { failure = "$field: erwartet ${value.display()}, erhalten ${actual.display()}."; break }
                }
            }
            val exportedName = action.exportParameter?.let { args[it]?.asText() }
            val exportValue = outputs[action.config.string("exportVariable").removePrefix("output.")]
            if (failure == null && exportedName != null && exportValue == null) failure = "Ausgabe für $exportedName fehlt."
            val children = if (failure == null) {
                runDslBlock(project, command.children, if (exportedName == null) scope else scope + (exportedName to exportValue!!))
            } else command.children.map { skipped(project, it) }
            val ownFailure = failure
            blocked = ownFailure != null
            actionResult(command, if (ownFailure == null) "PASSED" else "FAILED", steps, children, ownFailure)
        }
    }

    private fun skipped(project: Project, command: Command): Map<String, Any> =
        actionResult(command, "SKIPPED", project.actions.getValue(command.name).steps.map { stepResult(it, "SKIPPED") },
            command.children.map { skipped(project, it) }, "Eine abhängige Aktion ist fehlgeschlagen.")

    private fun actionResult(command: Command, status: String, steps: List<Map<String, Any>>,
                             children: List<Map<String, Any>>, message: String? = null) = buildMap<String, Any> {
        put("action", command.name)
        put("status", status)
        put("steps", steps)
        put("children", children)
        message?.let { put("message", it) }
    }

    private fun stepResult(step: Step, status: String, message: String? = null, request: RequestData? = null,
                           reply: WireResponse? = null, duration: Long? = null) = buildMap<String, Any> {
        put("id", step.id)
        put("service", step.service)
        put("operationId", step.operationId)
        put("status", status)
        message?.let { put("message", it) }
        request?.let { put("request", it.log()) }
        reply?.let { response ->
            put("response", buildMap<String, Any> {
                put("status", response.status)
                response.body?.let { put("body", it) }
            })
        }
        duration?.let { put("durationMs", it) }
    }

    private fun passed(result: Map<String, Any>): Boolean {
        @Suppress("UNCHECKED_CAST")
        val children = result["children"] as List<Map<String, Any>>
        return result["status"] != "FAILED" && children.all(::passed)
    }
}
