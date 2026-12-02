package com.srm.creditengine.api.error

import com.srm.creditengine.domain.shared.DomainException
import com.srm.creditengine.domain.shared.DuplicateReceivableException
import com.srm.creditengine.domain.shared.ExchangeRateUnavailableException
import com.srm.creditengine.domain.shared.IdempotencyKeyReusedException
import com.srm.creditengine.domain.shared.InvalidPricingInputException
import com.srm.creditengine.domain.shared.ReceivableAlreadySettledException
import com.srm.creditengine.domain.shared.RequestInProgressException
import com.srm.creditengine.domain.shared.ResourceNotFoundException
import com.srm.creditengine.domain.shared.UnsupportedCurrencyPairException
import com.srm.creditengine.infrastructure.web.CorrelationIdFilter
import jakarta.validation.ConstraintViolationException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import java.net.URI
import java.time.Instant
import org.hibernate.exception.ConstraintViolationException as HibernateConstraintViolation

/**
 * Camada única de tradução de erros para HTTP (RFC 7807).
 * Regras: nenhum erro responde 2xx, nenhuma exceção é engolida, 5xx nunca vaza detalhes internos,
 * e todo corpo carrega `code` estável (contrato com o frontend) e `correlationId` (rastreio nos logs).
 */
@RestControllerAdvice
class GlobalExceptionHandler : ResponseEntityExceptionHandler() {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(DomainException::class)
    fun handleDomain(ex: DomainException): ResponseEntity<ProblemDetail> {
        val status =
            when (ex) {
                is ResourceNotFoundException -> HttpStatus.NOT_FOUND
                is InvalidPricingInputException -> HttpStatus.UNPROCESSABLE_ENTITY
                is UnsupportedCurrencyPairException -> HttpStatus.UNPROCESSABLE_ENTITY
                is IdempotencyKeyReusedException -> HttpStatus.UNPROCESSABLE_ENTITY
                is DuplicateReceivableException -> HttpStatus.CONFLICT
                is ReceivableAlreadySettledException -> HttpStatus.CONFLICT
                is RequestInProgressException -> HttpStatus.CONFLICT
                is ExchangeRateUnavailableException -> HttpStatus.SERVICE_UNAVAILABLE
            }
        if (status.is5xxServerError) {
            log.error("Falha de negócio {}: {}", ex.code, ex.message)
        } else {
            log.info("Rejeitado {}: {}", ex.code, ex.message)
        }
        return problem(status, ex.code, ex.message ?: status.reasonPhrase)
    }

    /** Dois operadores liquidando o mesmo recebível ao mesmo tempo: o perdedor recebe 409 e pode reconsultar. */
    @ExceptionHandler(OptimisticLockingFailureException::class)
    fun handleOptimisticLock(ex: OptimisticLockingFailureException): ResponseEntity<ProblemDetail> {
        log.warn("Conflito de concorrência: {}", ex.message)
        return problem(
            HttpStatus.CONFLICT,
            "CONCURRENT_MODIFICATION",
            "O recebível foi alterado por outra operação simultânea. Consulte o estado atual antes de tentar novamente.",
        )
    }

    /** Última barreira: as constraints do banco. Mapeia as conhecidas para códigos de negócio. */
    @ExceptionHandler(DataIntegrityViolationException::class)
    fun handleIntegrity(ex: DataIntegrityViolationException): ResponseEntity<ProblemDetail> {
        val constraint = (ex.cause as? HibernateConstraintViolation)?.constraintName?.lowercase()
        log.warn("Violação de integridade (constraint={}): {}", constraint, ex.mostSpecificCause.message)
        return when (constraint) {
            "uk_receivable_natural_key" ->
                problem(HttpStatus.CONFLICT, "DUPLICATE_RECEIVABLE", "Já existe um recebível com este tipo, documento e cedente")
            "uk_settlement_receivable" ->
                problem(HttpStatus.CONFLICT, "ALREADY_SETTLED", "Recebível já foi liquidado")
            else ->
                problem(HttpStatus.CONFLICT, "DATA_INTEGRITY_VIOLATION", "A operação viola uma regra de integridade dos dados")
        }
    }

    @ExceptionHandler(ConstraintViolationException::class)
    fun handleConstraintViolation(ex: ConstraintViolationException): ResponseEntity<ProblemDetail> {
        val body = problemBody(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Parâmetros inválidos")
        body.setProperty(
            "errors",
            ex.constraintViolations.map { FieldError(it.propertyPath.toString().substringAfterLast('.'), it.message) },
        )
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body)
    }

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(ex: Exception): ResponseEntity<ProblemDetail> {
        log.error("Erro inesperado", ex)
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Erro interno. Informe o correlationId ao suporte.")
    }

    override fun handleMethodArgumentNotValid(
        ex: MethodArgumentNotValidException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val body = problemBody(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Um ou mais campos são inválidos")
        body.setProperty(
            "errors",
            ex.bindingResult.fieldErrors.map { FieldError(it.field, it.defaultMessage ?: "inválido") } +
                ex.bindingResult.globalErrors.map { FieldError(it.objectName, it.defaultMessage ?: "inválido") },
        )
        return ResponseEntity.badRequest().body(body)
    }

    override fun handleHandlerMethodValidationException(
        ex: HandlerMethodValidationException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val body = problemBody(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Parâmetros inválidos")
        body.setProperty(
            "errors",
            ex.parameterValidationResults.flatMap { result ->
                result.resolvableErrors.map { FieldError(result.methodParameter.parameterName ?: "param", it.defaultMessage ?: "inválido") }
            },
        )
        return ResponseEntity.badRequest().body(body)
    }

    /** Enriquece as respostas das exceções do próprio Spring MVC (JSON malformado, header ausente, tipo inválido...). */
    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val problem = (body as? ProblemDetail) ?: ProblemDetail.forStatus(statusCode)
        if (problem.properties?.containsKey("code") != true) {
            problem.setProperty("code", frameworkCode(ex, statusCode))
        }
        decorate(problem)
        return ResponseEntity.status(statusCode).headers(headers).body(problem)
    }

    private fun frameworkCode(
        ex: Exception,
        status: HttpStatusCode,
    ): String =
        when {
            ex is MissingRequestHeaderException -> "MISSING_HEADER"
            ex is org.springframework.http.converter.HttpMessageNotReadableException -> "MALFORMED_REQUEST"
            ex is org.springframework.beans.TypeMismatchException -> "INVALID_PARAMETER"
            status.value() == 404 -> "RESOURCE_NOT_FOUND"
            status.value() == 405 -> "METHOD_NOT_ALLOWED"
            else -> "REQUEST_ERROR"
        }

    private fun problem(
        status: HttpStatus,
        code: String,
        detail: String,
    ): ResponseEntity<ProblemDetail> = ResponseEntity.status(status).body(problemBody(status, code, detail))

    private fun problemBody(
        status: HttpStatus,
        code: String,
        detail: String,
    ): ProblemDetail =
        ProblemDetail.forStatusAndDetail(status, detail).apply {
            type = URI.create("https://srm.com/problems/${code.lowercase().replace('_', '-')}")
            title = status.reasonPhrase
            setProperty("code", code)
            decorate(this)
        }

    private fun decorate(problem: ProblemDetail) {
        problem.setProperty("timestamp", Instant.now().toString())
        CorrelationIdFilter.current()?.let { problem.setProperty("correlationId", it) }
    }

    data class FieldError(
        val field: String,
        val message: String,
    )
}
