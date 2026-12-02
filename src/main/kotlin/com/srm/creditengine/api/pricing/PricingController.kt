package com.srm.creditengine.api.pricing

import com.srm.creditengine.application.pricing.PricingSimulationService
import com.srm.creditengine.domain.fx.Currency
import com.srm.creditengine.domain.money.MoneyPolicy
import com.srm.creditengine.domain.pricing.PricingStrategyResolver
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.infrastructure.config.PricingProperties
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.NotNull
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

data class SimulationRequest(
    @field:NotNull val type: ReceivableType?,
    @field:NotNull
    @field:DecimalMin("0.01")
    @field:Digits(integer = 15, fraction = 2)
    val faceValue: BigDecimal?,
    @field:NotNull val dueDate: LocalDate?,
    @field:NotNull val paymentCurrency: Currency?,
)

data class SimulationResponse(
    val type: ReceivableType,
    val faceValue: BigDecimal,
    val operationDate: LocalDate,
    val dueDate: LocalDate,
    val termMonths: Int,
    val baseMonthlyRate: BigDecimal,
    val monthlySpread: BigDecimal,
    val monthlyRate: BigDecimal,
    val presentValue: BigDecimal,
    val discount: BigDecimal,
    val paymentCurrency: Currency,
    val paymentAmount: BigDecimal,
    val fxRate: BigDecimal?,
    val fxRateEffectiveAt: Instant?,
    val fxRateStale: Boolean,
)

data class ReceivableTypeResponse(
    val type: ReceivableType,
    val description: String,
    val baseMonthlyRate: BigDecimal,
    val monthlySpread: BigDecimal,
    val monthlyRate: BigDecimal,
)

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Precificação", description = "Simulação do deságio (sem efeitos colaterais)")
class PricingController(
    private val simulation: PricingSimulationService,
    private val resolver: PricingStrategyResolver,
    private val pricingProperties: PricingProperties,
) {
    @PostMapping("/pricing/simulations")
    @Operation(summary = "Simula valor presente, deságio e valor na moeda de pagamento")
    fun simulate(
        @Valid @RequestBody request: SimulationRequest,
    ): SimulationResponse {
        val result = simulation.simulate(request.type!!, request.faceValue!!, request.dueDate!!, request.paymentCurrency!!)
        val p = result.priced
        return SimulationResponse(
            type = p.quote.type,
            faceValue = p.quote.faceValue,
            operationDate = p.operationDate,
            dueDate = p.dueDate,
            termMonths = p.quote.termMonths,
            baseMonthlyRate = p.quote.baseMonthlyRate,
            monthlySpread = p.quote.monthlySpread,
            monthlyRate = p.quote.monthlyRate,
            presentValue = p.quote.presentValue,
            discount = p.quote.discount,
            paymentCurrency = p.paymentCurrency,
            paymentAmount = p.paymentAmount,
            fxRate = p.fxRate?.rate,
            fxRateEffectiveAt = p.fxRate?.effectiveAt,
            fxRateStale = result.fxRateStale,
        )
    }

    @GetMapping("/receivable-types")
    @Operation(summary = "Tipos de recebível suportados e suas taxas")
    fun types(): List<ReceivableTypeResponse> {
        val base = pricingProperties.baseMonthlyRate
        return ReceivableType.entries.map { type ->
            val strategy = resolver.resolve(type)
            ReceivableTypeResponse(
                type,
                type.description,
                MoneyPolicy.rate(base),
                MoneyPolicy.rate(strategy.monthlySpread),
                MoneyPolicy.rate(strategy.monthlyRate(base)),
            )
        }
    }
}
