package bau.controller

import bau.HttpProblem
import bau.processDsl.Command
import bau.processDsl.DslAnalyzer
import bau.processDsl.DslParser
import bau.processDsl.SourceRange
import bau.processDsl.identifier
import bau.registry.Project
import bau.registry.ProjectRegistry
import bau.service.DslRunner
import bau.string
import com.fasterxml.jackson.databind.JsonNode
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.*

@Profile("engine")
@RestController
@RequestMapping("/api")
class EngineController(private val registry: ProjectRegistry) {
    private val dslAnalyzer = DslAnalyzer()
    private val dslRunner = DslRunner(dslAnalyzer)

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
        return mapOf("dslErrors" to dslAnalyzer.dsl2TestCases(project, input.string("text")).errors)
    }

    @PostMapping("/run")
    fun run(@RequestBody input: JsonNode): Map<String, Any> =
        dslRunner.run(project(input), input.string("text"))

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
        DslParser(input.string("text")).parse().tests.forEach { it.actions.forEach(::collect) }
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
                    val props = dslAnalyzer.permissions(action, target, existing, cache)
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
