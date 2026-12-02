package com.srm.creditengine.api.settlement

import com.srm.creditengine.api.receivable.IDEMPOTENCY_HEADER
import com.srm.creditengine.api.receivable.toCreatedResponse
import com.srm.creditengine.application.settlement.SettleCommand
import com.srm.creditengine.application.settlement.SettlementService
import com.srm.creditengine.application.settlement.SettlementStatementQuery
import com.srm.creditengine.application.settlement.SettlementView
import com.srm.creditengine.application.settlement.StatementFilter
import com.srm.creditengine.application.settlement.StatementLine
import com.srm.creditengine.application.settlement.StatementTotal
import com.srm.creditengine.domain.fx.Currency
import com.srm.creditengine.domain.shared.InvalidPricingInputException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.springframework.beans.factory.annotation.Value
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class SettleRequest(
    @field:NotNull val paymentCurrency: Currency?,
)

data class StatementResponse(
    val content: List<StatementLine>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
    val totals: List<StatementTotal>,
)

@RestController
@Tag(name = "Liquidações", description = "Liquidação idempotente e extrato")
class SettlementController(
    private val service: SettlementService,
    private val statementQuery: SettlementStatementQuery,
    @Value("\${app.business-zone:America/Sao_Paulo}") private val businessZone: ZoneId,
) {
    @PostMapping("/api/v1/receivables/{id}/settlements")
    @Operation(
        summary = "Liquida o recebível (idempotente, ACID, auditável)",
        description =
            "Reprecifica na data de hoje, aplica a cotação vigente (USD) e grava uma liquidação imutável. " +
                "Repetir a mesma Idempotency-Key devolve a mesma liquidação. Liquidação concorrente ou repetida com outra chave: 409.",
    )
    fun settle(
        @PathVariable id: UUID,
        @Parameter(description = "Chave única por intenção de liquidação")
        @RequestHeader(IDEMPOTENCY_HEADER)
        @Size(min = 8, max = 100)
        idempotencyKey: String,
        @Valid @RequestBody request: SettleRequest,
    ): ResponseEntity<SettlementView> =
        service
            .settle(SettleCommand(id, request.paymentCurrency!!), idempotencyKey)
            .toCreatedResponse(URI.create("/api/v1/receivables/$id/settlement"))

    @GetMapping("/api/v1/receivables/{id}/settlement")
    @Operation(summary = "Liquidação de um recebível")
    fun get(
        @PathVariable id: UUID,
    ): SettlementView = service.findByReceivable(id)

    @GetMapping("/api/v1/settlements/statement")
    @Operation(summary = "Extrato de liquidações por período (datas de negócio, inclusivas), cedente e moeda")
    fun statement(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
        @RequestParam(required = false) assignorDocument: String?,
        @RequestParam(required = false) currency: Currency?,
        @RequestParam(defaultValue = "0") @Min(0) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): StatementResponse {
        if (to.isBefore(from)) throw InvalidPricingInputException("Período inválido: 'to' anterior a 'from'")
        if (from.plusYears(1).isBefore(to)) throw InvalidPricingInputException("Período máximo do extrato é de 1 ano")
        val filter =
            StatementFilter(
                from = from.atStartOfDay(businessZone).toInstant(),
                to = to.plusDays(1).atStartOfDay(businessZone).toInstant(),
                assignorDocument = assignorDocument?.filter(Char::isDigit)?.ifEmpty { null },
                paymentCurrency = currency,
            )
        val result = statementQuery.find(filter, page, size)
        val totalPages = if (result.totalElements == 0L) 0 else ((result.totalElements + size - 1) / size).toInt()
        return StatementResponse(result.lines, page, size, result.totalElements, totalPages, result.totals)
    }
}
