package bau

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.nio.file.Path

@SpringBootApplication(proxyBeanMethods = false)
class Application

fun main(args: Array<String>) {
    runApplication<Application>(*args)
}

internal val yaml = ObjectMapper(YAMLFactory())
    .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
internal val json = ObjectMapper()

internal fun readYaml(path: Path): JsonNode = java.nio.file.Files.newInputStream(path).use { yaml.readTree(it) }
internal fun JsonNode.fieldsMap(): Map<String, JsonNode> = fields().asSequence().associate { it.key to it.value }
internal fun JsonNode.string(name: String): String = path(name).asText()
internal fun property(node: JsonNode?, path: String): JsonNode? =
    path.split('.').fold(node) { current, part -> current?.get(part) }
internal fun errorBody(code: String, message: String) = mapOf("code" to code, "message" to message)

internal class HttpProblem(val status: Int, val code: String, override val message: String) : RuntimeException(message)

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(HttpProblem::class)
    internal fun problem(error: HttpProblem) =
        ResponseEntity.status(error.status).body(errorBody(error.code, error.message))

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun malformed() = ResponseEntity.badRequest().body(errorBody("INVALID_REQUEST", "Die Anfrage muss gültiges JSON enthalten."))
}
