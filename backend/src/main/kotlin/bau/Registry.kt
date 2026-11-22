package bau

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path

internal data class Parameter(val schema: JsonNode, val required: Boolean)
internal data class Operation(
    val method: String, val path: String, val base: String,
    val parameters: Map<String, Parameter>, val bodySchema: JsonNode, val bodyRequired: Boolean,
    val statuses: Set<String>, val responseSchemas: Map<String, JsonNode>
)
internal data class Step(val id: String, val service: String, val operationId: String, val operation: Operation, val config: JsonNode) {
    val inputs = config.path("inputs").fieldsMap().mapValues { it.value.asText() }
    val status = config.path("status").asInt()
    val checks = config.path("checks").toList()
    val fields = config.at("/body/fromDslFields")
}
internal data class Action(val steps: List<Step>, val config: JsonNode) {
    val response = steps.single { it.id == config.string("assertResponse") }
    val dynamic = steps.filterNot { it.fields.isMissingNode }.associateWith { step ->
        val permission = steps.single { it.id == step.fields.string("response") }
        val schema = permission.operation.responseSchemas[permission.status.toString()]
        val available = schema?.path("properties")?.path(step.fields.string("property"))?.path("properties")?.fieldsMap().orEmpty()
        step.operation.bodySchema.path("properties").fieldsMap().filterKeys { it in available }
    }
    val parameters: Map<String, Parameter> = buildMap {
        for (step in steps) {
            for ((target, source) in step.inputs) {
                if (!source.startsWith("dsl.")) continue
                val parameter = step.operation.parameters.getValue(target)
                val name = source.removePrefix("dsl.")
                put(name, Parameter(parameter.schema, parameter.required || get(name)?.required == true))
            }
            for ((name, schema) in dynamic[step].orEmpty()) {
                put(name, Parameter(schema, step.operation.parameters["body.$name"]?.required == true))
            }
        }
        for ((name, value) in config.path("parameters").fieldsMap()) {
            putIfAbsent(name, Parameter(json.createObjectNode().put("type", "string"), value.path("required").asBoolean()))
        }
    }
    val exportParameter = config.path("parameters").fieldsMap().entries
        .firstOrNull { it.value.path("outputVariable").asBoolean() }?.key
}
internal data class Project(val projectId: String, val displayName: String, val actions: Map<String, Action>)

@Profile("engine")
@Component
class Registry(@Value("\${bau.inputs:inputs}") inputDir: String) {
    internal val projects: Map<String, Project> = load(Path.of(inputDir).toAbsolutePath().normalize())

    private fun load(dir: Path): Map<String, Project> {
        val projects = linkedMapOf<String, Project>()
        Files.list(dir).use { files ->
            files.filter { it.fileName.toString().endsWith(".workflow.yaml") }.sorted().forEach { file ->
                val project = try { project(file) }
                catch (error: Exception) { throw IllegalArgumentException("Workflow $file: ${error.message}", error) }
                require(projects.putIfAbsent(project.projectId, project) == null) { "Doppelte projectId: ${project.projectId}" }
            }
        }
        require(projects.isNotEmpty()) { "Keine Workflow-Dateien in $dir." }
        return projects.toMap()
    }

    private fun project(file: Path): Project {
        val config = readYaml(file)
        val id = config.string("projectId")
        require(id.isNotBlank() && file.fileName.toString() == "$id.workflow.yaml") { "Dateiname und projectId stimmen nicht überein." }
        val services = config.path("services").fieldsMap().mapValues { (_, service) ->
            val name = service.string("openapi")
            val path = file.parent.resolve(name).normalize()
            require(path != file.parent && path.startsWith(file.parent) && path.fileName.toString().startsWith("$id-") &&
                name.endsWith("-api.yaml")) { "Ungültige OpenAPI-Datei: $name" }
            operations(readYaml(path), service.path("baseUrl").takeIf { it.isTextual }?.asText())
        }
        val definitions = config.path("operations").fieldsMap()
        require(services.isNotEmpty() && definitions.isNotEmpty()) { "Dienste und Aktionen werden benötigt." }
        val variants = linkedMapOf<String, JsonNode>()
        for ((name, action) in definitions) {
            require(identifier.matches(name)) { "Ungültiger Aktionsname: $name" }
            for ((variant, settings) in action.path("variants").fieldsMap()) {
                require(identifier.matches(variant) && settings.isObject) { "$name: ungültige Variante." }
                val variantName = "$name-$variant"
                require(variantName !in definitions && variantName !in variants) { "Doppelte Aktion: $variantName" }
                variants[variantName] = json.createObjectNode()
                    .setAll<com.fasterxml.jackson.databind.node.ObjectNode>(action.fieldsMap())
                    .setAll<com.fasterxml.jackson.databind.node.ObjectNode>(settings.fieldsMap())
            }
        }
        val actions = (definitions + variants).mapValues { (name, action) ->
            val steps = action.path("steps").map { step ->
                val service = step.string("service")
                val operationId = step.string("operationId")
                val operation = requireNotNull(services[service]?.get(operationId)) { "$name: unbekannte Operation $service/$operationId" }
                Step(step.string("id"), service, operationId, operation, step).also {
                    require(it.id.isNotBlank() && it.status.toString() in operation.statuses) { "$name: ungültiger Schrittstatus oder ID." }
                    require(operation.parameters.keys.containsAll(it.inputs.keys)) { "$name: ungültige Parameterbindung." }
                    require(it.inputs.values.all { source -> source.substringBefore('.') in setOf("dsl", "literal", "output", "context") &&
                        '.' in source }) { "$name: ungültige Bindungsquelle." }
                    require(operation.parameters.filter { (target, param) -> param.required && !target.startsWith("body.") }.keys
                        .all { key -> key in it.inputs }) { "$name: erforderliche Parameterbindung fehlt." }
                }
            }
            require(steps.map { it.id }.distinct().size == steps.size) { "$name: Schrittnamen müssen eindeutig sein." }
            for ((index, step) in steps.withIndex()) {
                if (!step.fields.isMissingNode) require(steps.take(index).any { it.id == step.fields.string("response") }) {
                    "$name: dynamische Felder benötigen eine vorherige Antwort."
                }
                for (check in step.checks) when (check.string("type")) {
                    "operationAllowed" -> Unit
                    "requestFieldsAllowed" -> require(steps.drop(index + 1).any { it.id == check.string("request") })
                    "responseFieldsAllowed" -> require(steps.take(index).any { it.id == check.string("permissionsResponse") })
                    else -> error("$name: unbekannte Schrittprüfung ${check.string("type")}.")
                }
            }
            Action(steps, action)
        }
        return Project(id, config.string("displayName").ifBlank { id }, actions)
    }

    private fun operations(api: JsonNode, baseOverride: String?): Map<String, Operation> {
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
