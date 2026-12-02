package com.srm.creditengine.api.fx

import com.srm.creditengine.api.PageResponse
import com.srm.creditengine.application.fx.ExchangeRateService
import com.srm.creditengine.application.fx.ExchangeRateView
import com.srm.creditengine.domain.fx.Currency
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.net.URI
import java.time.Instant

data class RegisterExchangeRateRequest(
    @field:NotNull val baseCurrency: Currency?,
    @field:NotNull val quoteCurrency: Currency?,
    @field:NotNull
    @field:DecimalMin(value = "0", inclusive = false)
    @field:Digits(integer = 10, fraction = 8)
    val rate: BigDecimal?,
    /** Início da vigência. Ausente = agora. Pode ser futura (vigência agendada). */
    val effectiveAt: Instant? = null,
)

@RestController
@RequestMapping("/api/v1/exchange-rates")
@Tag(name = "Câmbio", description = "Cotações USD/BRL com vigência e histórico imutável")
class ExchangeRateController(
    private val service: ExchangeRateService,
) {
    @PostMapping
    @Operation(summary = "Registra uma nova vigência de cotação (atualização manual pela mesa)")
    fun register(
        @Valid @RequestBody request: RegisterExchangeRateRequest,
    ): ResponseEntity<ExchangeRateView> {
        val created = service.register(request.baseCurrency!!, request.quoteCurrency!!, request.rate!!, request.effectiveAt)
        return ResponseEntity.created(URI.create("/api/v1/exchange-rates/${created.id}")).body(created)
    }

    @GetMapping("/current")
    @Operation(summary = "Cotação vigente agora para o par")
    fun current(
        @RequestParam(defaultValue = "USD") base: Currency,
        @RequestParam(defaultValue = "BRL") quote: Currency,
    ): ExchangeRateView = service.current(base, quote)

    @GetMapping
    @Operation(summary = "Histórico de vigências, mais recente primeiro")
    fun history(
        @RequestParam(defaultValue = "USD") base: Currency,
        @RequestParam(defaultValue = "BRL") quote: Currency,
        @RequestParam(defaultValue = "0") @Min(0) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): PageResponse<ExchangeRateView> = PageResponse.of(service.history(base, quote, page, size)) { it }
}
