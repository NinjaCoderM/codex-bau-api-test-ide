package bau.registry

import bau.fieldsMap
import bau.json
import bau.openapi.OpenApiOperationExtractor
import bau.openapi.Operation
import bau.openapi.Parameter
import bau.processDsl.identifier
import bau.readYaml
import bau.string
import com.fasterxml.jackson.databind.JsonNode
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path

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
class ProjectRegistry(@Value("\${bau.inputs:inputs}") inputDir: String) {
    private val operationExtractor = OpenApiOperationExtractor()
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
            operationExtractor.extract(readYaml(path), service.path("baseUrl").takeIf { it.isTextual }?.asText())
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
}
