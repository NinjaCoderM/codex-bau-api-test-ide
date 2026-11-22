package bau

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Profile
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Path
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class WireResponse(val status: Int, val body: JsonNode?, val headers: java.net.http.HttpHeaders)
internal val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build()

internal fun exchange(method: String, url: String, headers: Map<String, String>, body: JsonNode?): WireResponse {
    val request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
    headers.forEach(request::header)
    val publisher = if (body == null) HttpRequest.BodyPublishers.noBody() else {
        if (headers.keys.none { it.equals("Content-Type", true) }) request.header("Content-Type", "application/json")
        HttpRequest.BodyPublishers.ofString(body.toString())
    }
    val response = http.send(request.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString())
    val raw = response.body()
    val result = if (raw.isEmpty()) null else runCatching { json.readTree(raw) }.getOrElse { json.nodeFactory.textNode(raw) }
    return WireResponse(response.statusCode(), result, response.headers())
}

@Profile("permission")
@RestController
class PermissionMock(@Value("\${bau.inputs:inputs}") inputs: String) {
    private val paths = readYaml(Path.of(inputs, "document-shema-permission-api.yaml")).path("paths")
    private val roles = paths.at("/~1roles/get/responses/200/content/application~1json/example")
    private val permissions = paths.at("/~1roles~1{roleId}~1permissions/get/responses/200/content/application~1json/examples")
        .map { it.path("value") }.associateBy { it.string("roleId") }

    @GetMapping("/roles")
    fun roles(): JsonNode = roles

    @GetMapping("/roles/{roleId}/permissions")
    fun permissions(@PathVariable roleId: String): JsonNode = permissions[roleId]
        ?: throw HttpProblem(404, "ROLE_NOT_FOUND", "Rolle $roleId wurde nicht gefunden.")
}

@Profile("document")
@RestController
class DocumentMock(@Value("\${bau.permission-url:http://localhost:8081}") private val permissionUrl: String) {
    private data class Draft(val fields: ObjectNode, val version: Int = 1, val published: Boolean = false)
    private val documents = ConcurrentHashMap<UUID, Draft>()

    private fun rights(role: String, operation: String): JsonNode {
        val reply = try {
            exchange("GET", "$permissionUrl/roles/${encode(role)}/permissions", emptyMap(), null)
        } catch (error: Exception) {
            throw HttpProblem(503, "PERMISSIONS_UNAVAILABLE", "Rollenrechte sind nicht verfügbar.")
        }
        val permission = reply.body
        if (reply.status == 404) throw HttpProblem(403, "FORBIDDEN", "Die Rolle hat keine Berechtigungen.")
        if (reply.status != 200 || permission == null || permission.string("roleId") != role) {
            throw HttpProblem(503, "PERMISSIONS_UNAVAILABLE", "Rollenrechte sind nicht verfügbar.")
        }
        if (permission.path("operations").none { it.asText() == "documents.$operation" }) {
            throw HttpProblem(403, "FORBIDDEN", "Das Operationsrecht fehlt.")
        }
        return permission.path("fields")
    }

    private fun writable(body: JsonNode, rights: JsonNode, allowed: Set<String>, required: Set<String> = emptySet()) {
        if (!body.isObject || body.isEmpty || !body.fieldsMap().keys.containsAll(required)) {
            throw HttpProblem(400, "INVALID_DOCUMENT", "Es fehlen erforderliche Eingaben.")
        }
        for ((name, value) in body.fieldsMap()) {
            if (name !in allowed || !value.isTextual || (name in setOf("projectName", "contractor") && value.asText().isEmpty())) {
                throw HttpProblem(400, "INVALID_DOCUMENT", "Ungültiges Feld: $name.")
            }
            if (!rights.path(name).path("write").asBoolean()) {
                throw HttpProblem(403, "FORBIDDEN", "Schreibrecht für $name fehlt.")
            }
        }
    }

    private fun requireDocument(id: UUID): Draft = documents[id]
        ?: throw HttpProblem(404, "DOCUMENT_NOT_FOUND", "Dokument wurde nicht gefunden.")

    private fun projection(id: UUID, draft: Draft, rights: JsonNode, published: Boolean): ObjectNode =
        json.createObjectNode().apply {
            put("documentId", id.toString())
            put(if (published) "publishedVersion" else "draftVersion", draft.version)
            put("status", if (published) "APPROVED" else "DRAFT")
            for ((field, value) in draft.fields.fieldsMap()) {
                if (rights.path(field).path("read").asBoolean()) set<JsonNode>(field, value)
            }
        }

    @PostMapping("/documents/init")
    fun init(@RequestHeader("X-Role") role: String, @RequestBody body: JsonNode): ResponseEntity<JsonNode> {
        val permission = rights(role, "init")
        val required = setOf("projectName", "contractor")
        writable(body, permission, required, required)
        val fields = (body as ObjectNode).deepCopy()
        if (permission.path("internalComment").path("write").asBoolean()) fields.put("internalComment", "")
        else fields.putNull("internalComment")
        val id = UUID.randomUUID()
        val draft = Draft(fields)
        documents[id] = draft
        return ResponseEntity.status(201).body(projection(id, draft, permission, false))
    }

    @PutMapping("/documents/{id}/draft")
    fun save(@PathVariable id: UUID, @RequestHeader("X-Role") role: String, @RequestBody body: JsonNode): JsonNode {
        val permission = rights(role, "saveDraft")
        writable(body, permission, setOf("projectName", "contractor", "description", "internalComment"))
        val draft = documents.compute(id) { _, existing ->
            val current = existing ?: requireDocument(id)
            if (current.published) throw HttpProblem(409, "DOCUMENT_APPROVED", "Das Dokument ist bereits freigegeben.")
            current.copy(fields = current.fields.deepCopy().setAll<ObjectNode>(body as ObjectNode))
        }!!
        return projection(id, draft, permission, false)
    }

    @PostMapping("/documents/{id}/approve")
    fun approve(@PathVariable id: UUID, @RequestHeader("X-Role") role: String): JsonNode {
        rights(role, "approve")
        val draft = documents.compute(id) { _, existing ->
            val current = existing ?: requireDocument(id)
            if (current.published) throw HttpProblem(409, "DOCUMENT_APPROVED", "Es gibt keinen freizugebenden Entwurf.")
            current.copy(published = true)
        }!!
        return json.createObjectNode().put("documentId", id.toString())
            .put("publishedVersion", draft.version).put("status", "APPROVED")
    }

    @GetMapping("/documents/{id}/draft")
    fun draft(@PathVariable id: UUID, @RequestHeader("X-Role") role: String): JsonNode =
        projection(id, requireDocument(id), rights(role, "getDraft"), false)

    @GetMapping("/documents/{id}")
    fun read(@PathVariable id: UUID, @RequestHeader("X-Role") role: String): ResponseEntity<JsonNode> {
        val permission = rights(role, "getPublished")
        val draft = requireDocument(id)
        if (!draft.published) throw HttpProblem(404, "DOCUMENT_NOT_FOUND", "Keine freigegebene Version vorhanden.")
        if (role == "Administrator" && draft.fields.path("internalComment").isNull) {
            return ResponseEntity.status(500).body(json.createObjectNode().put("code", "DOCUMENT_RENDER_ERROR")
                .put("message", "Failed to render internalComment").put("exceptionType", "NullPointerException"))
        }
        return ResponseEntity.ok(projection(id, draft, permission, true))
    }

    @PostMapping("/documents/search")
    fun search(@RequestHeader("X-Role") role: String, @RequestBody body: JsonNode): JsonNode {
        val permission = rights(role, "search")
        val items = json.createArrayNode()
        for ((id, draft) in documents.entries.sortedBy { it.key }) {
            if (!draft.published || body.fieldsMap().any { (name, value) ->
                    if (name == "documentId") value.asText() != id.toString() else draft.fields.path(name) != value
                }) continue
            val item = projection(id, draft, permission, true)
            item.retain("documentId", "projectName", "status")
            items.add(item)
        }
        return json.createObjectNode().set<JsonNode>("items", items)
    }
}

internal fun encode(value: String) = java.net.URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

