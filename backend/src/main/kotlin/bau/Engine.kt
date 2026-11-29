package bau

import bau.registry.Action
import bau.registry.Project
import bau.registry.ProjectRegistry
import bau.registry.Step
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.*

private data class RequestData(val method: String, val url: String, val headers: Map<String, String>, val body: JsonNode?) {
    fun send() = exchange(method, url, headers, body)
    fun log() = buildMap<String, Any> {
        put("method", method)
        put("url", url)
        headers.entries.firstOrNull { it.key.equals("X-Role", true) }?.let { put("role", it.value) }
        body?.let { put("body", it) }
    }
}

private fun elapsed(start: Long) = (System.nanoTime() - start) / 1_000_000
private fun JsonNode?.display() = this?.toString() ?: "(Feld fehlt)"
private fun property(node: JsonNode?, path: String): JsonNode? =
    path.split('.').fold(node) { current, part -> current?.get(part) }

@Profile("engine")
@RestController
@RequestMapping("/api")
class EngineController(private val registry: ProjectRegistry) {
    @GetMapping("/projects")
    fun projects() = mapOf("projects" to registry.projects.values.map {
        mapOf("projectId" to it.projectId, "displayName" to it.displayName)
    })

    private fun project(input: JsonNode): Project = registry.projects[input.string("projectId")]
        ?.takeIf { input.path("projectId").isTextual && input.path("text").isTextual }
        ?: throw HttpProblem(400, "INVALID_REQUEST", "Eine bekannte projectId und DSL-Text werden benötigt.")

    @PostMapping("/analyze")
    fun analyze(@RequestBody input: JsonNode): Map<String, Any> {
        val project = project(input)
        return mapOf("dslErrors" to validate(project, input.string("text")).errors)
    }

    @PostMapping("/run")
    fun run(@RequestBody input: JsonNode): Map<String, Any> {
        val start = System.nanoTime()
        val project = project(input)
        val (testMap, dslError) = validate(project, input.string("text"))
        if (dslError.isNotEmpty()) return mapOf(
            "status" to "INVALID", "dslErrors" to dslError, "tests" to emptyList<Any>(), "durationMs" to elapsed(start)
        )
        val tests = testMap.map { test ->
            val actions = runBlock(project, test.actions, emptyMap())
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

    private fun validate(project: Project, text: String): Parsed {
        val parsed = Parser(text).parse()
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

    private fun permissions(action: Action, target: Step, args: Map<String, Argument>, cache: MutableMap<String, JsonNode?>): JsonNode? {
        val step = action.steps.single { it.id == target.fields.string("response") }
        if (step.inputs.values.any { source ->
            source.startsWith("dsl.") && (args[source.removePrefix("dsl.")] == null ||
                variable.containsMatchIn(args.getValue(source.removePrefix("dsl.")).value.asText()))
        }) return null
        val unavailable = com.fasterxml.jackson.databind.node.MissingNode.getInstance()
        return try {
            val request = request(step, action, args.mapValues { it.value.value }, emptyMap(), emptyMap())
            val body = cache.getOrPut(request.url) {
                request.send().takeIf { it.status == step.status }?.body
            }
            property(body, target.fields.string("property"))?.takeIf { it.isObject } ?: unavailable
        } catch (_: Exception) {
            unavailable
        }
    }

    private fun request(step: Step, action: Action, args: Map<String, JsonNode>, output: Map<String, JsonNode>, scope: Map<String, JsonNode>): RequestData {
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

    private fun check(step: Step, action: Action, answers: Map<String, WireResponse>, args: Map<String, JsonNode>): String? {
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

    private fun runBlock(project: Project, commands: List<Command>, scope: Map<String, JsonNode>): List<Map<String, Any>> {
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
                    request = request(step, action, args, outputs, scope)
                    reply = request.send()
                    answers[step.id] = reply
                    val expected = if (step == action.response && step.config.path("statusFromAssertion").asBoolean()) {
                        command.assertions["status"]?.value?.asInt() ?: step.status
                    } else step.status
                    failure = if (reply.status == expected) check(step, action, answers, args)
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
                runBlock(project, command.children, if (exportedName == null) scope else scope + (exportedName to exportValue!!))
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

    @PostMapping("/complete")
    fun complete(@RequestBody input: JsonNode): Map<String, Any> {
        val project = project(input)
        val lines = input.string("text").lines()
        val position = input.path("position")
        val lineNumber = position.path("lineNumber").asInt()
        val column = position.path("column").asInt()
        val line = lines.getOrNull(lineNumber - 1)
        if (line == null || column !in 1..line.length + 1 ||
            !position.path("lineNumber").isIntegralNumber || !position.path("column").isIntegralNumber) {
            throw HttpProblem(400, "INVALID_POSITION", "Die Position liegt außerhalb des DSL-Texts.")
        }
        val before = line.take(column - 1)
        val token = before.trimStart()
        val indent = before.length - token.length
        val items = mutableListOf<Map<String, Any>>()
        fun item(label: String, kind: String, insert: String, prefix: String) {
            if (!label.startsWith(prefix.trimStart('"'), ignoreCase = true)) return
            val remainder = line.drop(column - 1)
            val overlap = (minOf(remainder.length, insert.length) downTo 1)
                .firstOrNull { remainder.startsWith(insert.takeLast(it)) } ?: 0
            items.add(mapOf(
                "label" to label, "kind" to kind, "insertText" to insert.dropLast(overlap),
                "range" to SourceRange(lineNumber, column - prefix.length, lineNumber, column)
            ))
        }
        val commands = mutableMapOf<Int, Command>()
        fun collect(command: Command) {
            commands[command.line.number] = command
            command.children.forEach(::collect)
        }
        Parser(input.string("text")).parse().tests.forEach { it.actions.forEach(::collect) }
        val ancestors = mutableListOf<Command>()
        for ((index, raw) in lines.take(lineNumber - 1).withIndex()) {
            if (raw.isNotBlank() && !raw.first().isWhitespace()) ancestors.clear()
            val command = commands[index + 1] ?: continue
            while (ancestors.lastOrNull()?.line?.indent?.let { it >= command.line.indent } == true) ancestors.removeLast()
            ancestors.add(command)
        }
        val scope = ancestors.filter { it.line.indent < indent }
        if (indent == 0 && !token.contains(' ')) item("test", "keyword", "test \"Name\":", token)
        val first = identifier.find(token)?.takeIf { it.range.first == 0 }?.value
        val direct = project.actions[first]
        val parentCommand = scope.lastOrNull()
        val parent = project.actions[parentCommand?.name]
        if (indent > 0 && !token.contains(' ') && !token.contains('=')) {
            project.actions.keys.forEach { item(it, "action", "$it ", token) }
            if (parent != null) item("expect", "keyword", "expect ", token)
        }
        val action = direct ?: parent
        if (action != null) {
            val prefix = token.takeLastWhile { it.isLetterOrDigit() || it in "_-" }
            val valueInput = Regex("""([A-Za-z_][A-Za-z0-9_-]*)\s*=\s*("[^"]*|[^\s"]*)$""").find(token)
            if (valueInput != null) {
                val (name, typed) = valueInput.destructured
                val schema = action.parameters[name]?.schema
                if (name == "status" && token.startsWith("expect ")) {
                    action.response.operation.statuses.filter { it.all(Char::isDigit) }.forEach { item(it, "value", it, typed) }
                } else schema?.path("enum")?.forEach { value ->
                    item(value.asText(), "value", value.toString(), typed)
                }
                val visible = scope.mapNotNull { command ->
                    project.actions[command.name]?.exportParameter?.let { command.args[it]?.value?.asText() }
                }.distinct()
                for (nameValue in visible) {
                    val reference = "$" + "{" + nameValue + "}"
                    item(reference, "variable", "\"" + reference + "\"", typed)
                }
            } else if (token.startsWith("expect ")) {
                item("status", "parameter", "status=", prefix)
                action.response.operation.responseSchemas.values.flatMap { it.path("properties").fieldNames().asSequence().toList() }
                    .distinct().filterNot { it == "status" }.forEach { item(it, "parameter", "$it=", prefix) }
            } else if (direct == null || token.length > first.orEmpty().length) {
                val existing = (if (direct == null) parentCommand else commands[lineNumber])?.args.orEmpty()
                val hidden = mutableSetOf<String>()
                val cache = mutableMapOf<String, JsonNode?>()
                for ((target, fields) in action.dynamic) {
                    val props = permissions(action, target, existing, cache)
                    hidden.addAll(fields.keys.filter { props?.path(it)?.path(target.fields.string("permission"))?.asBoolean() != true })
                }
                action.parameters.entries.sortedByDescending { it.value.required }.forEach { (name, _) ->
                    if (name !in hidden && name !in existing) item(name, "parameter", "$name=", prefix)
                }
            }
        }
        return mapOf("items" to items)
    }
}
