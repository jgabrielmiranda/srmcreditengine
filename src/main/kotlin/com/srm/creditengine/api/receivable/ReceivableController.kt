package com.srm.creditengine.api.receivable

import com.srm.creditengine.api.receivable.dto.RegisterReceivableRequest
import com.srm.creditengine.api.shared.IDEMPOTENCY_HEADER
import com.srm.creditengine.api.shared.dto.PageResponse
import com.srm.creditengine.api.shared.toCreatedResponse
import com.srm.creditengine.application.audit.AuditEventView
import com.srm.creditengine.application.receivable.ReceivableFilter
import com.srm.creditengine.application.receivable.ReceivableQueryService
import com.srm.creditengine.application.receivable.ReceivableRegistrationService
import com.srm.creditengine.application.receivable.ReceivableView
import com.srm.creditengine.domain.receivable.ReceivableStatus
import com.srm.creditengine.domain.receivable.ReceivableType
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Size
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.time.LocalDate
import java.util.UUID

@RestController
@RequestMapping("/api/v1/receivables")
@Tag(name = "Recebíveis", description = "Cadastro idempotente, consulta e trilha de auditoria")
class ReceivableController(
    private val registration: ReceivableRegistrationService,
    private val queries: ReceivableQueryService,
) {
    @PostMapping
    @Operation(
        summary = "Cadastra um recebível (idempotente)",
        description =
            "Mesma Idempotency-Key + mesmo payload: devolve o recebível original (Idempotent-Replayed: true). " +
                "Mesma chave + payload diferente: 422. Mesmo título (tipo, documento, cedente) com outra chave: 409.",
    )
    fun register(
        @Parameter(description = "Chave única por intenção de cadastro (ex.: UUID gerado no cliente)")
        @RequestHeader(IDEMPOTENCY_HEADER)
        @Size(min = 8, max = 100)
        idempotencyKey: String,
        @Valid @RequestBody request: RegisterReceivableRequest,
    ): ResponseEntity<ReceivableView> {
        val result = registration.register(request.toCommand(), idempotencyKey)
        return result.toCreatedResponse(URI.create("/api/v1/receivables/${result.body.id}"))
    }

    @GetMapping
    @Operation(summary = "Consulta paginada (server-side) com filtros")
    fun search(
        @RequestParam(required = false) type: ReceivableType?,
        @RequestParam(required = false) status: ReceivableStatus?,
        @RequestParam(required = false) assignor: String?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) dueFrom: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) dueTo: LocalDate?,
        @RequestParam(defaultValue = "0") @Min(0) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): PageResponse<ReceivableView> =
        PageResponse.of(queries.search(ReceivableFilter(type, status, assignor, dueFrom, dueTo), page, size)) { it }

    @GetMapping("/{id}")
    @Operation(summary = "Detalhe do recebível")
    fun get(
        @PathVariable id: UUID,
    ): ReceivableView = queries.get(id)

    @GetMapping("/{id}/audit-trail")
    @Operation(summary = "Trilha de auditoria (eventos imutáveis, em ordem cronológica)")
    fun auditTrail(
        @PathVariable id: UUID,
    ): List<AuditEventView> = queries.auditTrail(id)
}
