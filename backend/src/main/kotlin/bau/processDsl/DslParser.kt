package bau.processDsl

import bau.json
import com.fasterxml.jackson.databind.JsonNode

data class SourceRange(val startLineNumber: Int, val startColumn: Int, val endLineNumber: Int, val endColumn: Int)
data class DslError(val code: String, val message: String, val range: SourceRange)
internal data class Argument(val value: JsonNode, val range: SourceRange)
internal data class Line(val number: Int, val indent: Int, val content: String) {
    fun range(start: Int = 0, end: Int = content.length) =
        SourceRange(number, indent + start + 1, number, indent + maxOf(start + 1, end) + 1)
}
internal data class Command(val name: String, val line: Line) {
    val args = linkedMapOf<String, Argument>()
    val assertions = linkedMapOf<String, Argument>()
    val children = mutableListOf<Command>()
}
internal data class TestCase(val name: String, val testRailID: String?, val actions: List<Command>)
internal data class ParsedDSL(val tests: List<TestCase>, val errors: List<DslError>)

private val argument = Regex("""([A-Za-z_][A-Za-z0-9_-]*)[ \t]*=[ \t]*("(?:[^"\\]|\\.)*"|-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?|true|false|null)(?=\s|$)""")
private val quoted = """"(?:[^"\\]|\\.)*""""
private val testHeader = Regex("""test\s+($quoted)(?:\s+testRailID=($quoted))?\s*:""")

internal class DslParser(text: String) {
    private val errors = mutableListOf<DslError>()
    private val lines = text.lines().mapIndexedNotNull { index, raw ->
        if (raw.isBlank()) return@mapIndexedNotNull null
        val prefix = raw.takeWhile { it == ' ' || it == '\t' }
        val line = Line(index + 1, prefix.length, raw.substring(prefix.length).trimEnd())
        if ('\t' in prefix || prefix.length % 4 != 0) report("INDENT", "Vier Leerzeichen pro Ebene erwartet.", line.range())
        line
    }
    private var index = 0

    fun parse(): ParsedDSL {
        val tests = mutableListOf<TestCase>()
        while (index < lines.size) {
            val line = lines[index++]
            val match = testHeader.matchEntire(line.content)
            if (line.indent != 0 || match == null) {
                report("TEST_HEADER", "Testkopf erwartet.", line.range())
                continue
            }
            val name = read(match.groupValues[1], line, 0)?.asText()
            val id = match.groups[2]?.value?.let { read(it, line, 0)?.asText() }
            val actions = mutableListOf<Command>()
            while (index < lines.size && lines[index].indent > 0) {
                if (lines[index].indent != 4) {
                    val invalid = lines[index++]
                    report("INDENT", "Aktion auf der ersten Einrückungsebene erwartet.", invalid.range())
                } else actions.add(command())
            }
            if (actions.isEmpty()) report("EMPTY_TEST", "Der Test benötigt mindestens eine Aktion.", line.range())
            if (name != null) tests.add(TestCase(name, id, actions))
        }
        if (lines.isEmpty()) errors.add(DslError("EMPTY_DSL", "Ein Test wird benötigt.", SourceRange(1, 1, 1, 1)))
        return ParsedDSL(tests, errors)
    }

    private fun command(): Command {
        val line = lines[index++]
        val name = identifier.find(line.content)?.takeIf { it.range.first == 0 }?.value.orEmpty()
        val command = Command(name, line)
        if (name.isEmpty() || name == "expect") report("ACTION", "Aktion erwartet.", line.range())
        else arguments(line, name.length, command.args)
        while (index < lines.size && lines[index].indent > line.indent) {
            val next = lines[index]
            if (next.indent != line.indent + 4) {
                index++
                report("INDENT", "Genau eine Einrückungsebene erwartet.", next.range())
            } else if (next.content == "expect" || next.content.startsWith("expect ")) {
                index++
                arguments(next, 6, command.assertions, required = true)
            } else if (Regex("^[A-Za-z_][A-Za-z0-9_-]*\\s*=").containsMatchIn(next.content)) {
                index++
                arguments(next, 0, command.args)
            } else command.children.add(command())
        }
        return command
    }

    private fun arguments(line: Line, offset: Int, target: MutableMap<String, Argument>, required: Boolean = false) {
        var at = offset
        while (at < line.content.length) {
            while (at < line.content.length && line.content[at].isWhitespace()) at++
            if (at == line.content.length) return
            val match = argument.matchAt(line.content, at)
            if (match == null) {
                report("ARGUMENT", "Parameter in der Form name=wert erwartet.", line.range(at))
                return
            }
            val (name, raw) = match.destructured
            val range = line.range(at, match.range.last + 1)
            val value = read(raw, line, at)
            if (value != null && target.putIfAbsent(name, Argument(value, range)) != null) {
                report("DUPLICATE_PARAMETER", "Parameter $name kommt mehrfach vor.", range)
            }
            at = match.range.last + 1
        }
        if (required && offset == line.content.length) report("ARGUMENT", "Erwartung angeben.", line.range())
    }

    private fun read(raw: String, line: Line, start: Int): JsonNode? =
        runCatching { json.readTree(raw) }.getOrElse {
            report("VALUE", "Ungültiger Wert.", line.range(start))
            null
        }

    private fun report(code: String, message: String, range: SourceRange) {
        errors.add(DslError(code, message, range))
    }
}
