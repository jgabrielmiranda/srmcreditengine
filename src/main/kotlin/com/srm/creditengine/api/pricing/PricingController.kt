package com.srm.creditengine.api.pricing

import com.srm.creditengine.api.pricing.dto.ReceivableTypeResponse
import com.srm.creditengine.api.pricing.dto.SimulationRequest
import com.srm.creditengine.api.pricing.dto.SimulationResponse
import com.srm.creditengine.application.pricing.PricingSimulationService
import com.srm.creditengine.domain.pricing.PricingStrategyResolver
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.infrastructure.config.PricingProperties
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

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
    ): SimulationResponse =
        SimulationResponse.from(
            simulation.simulate(request.type!!, request.faceValue!!, request.dueDate!!, request.paymentCurrency!!),
        )

    @GetMapping("/receivable-types")
    @Operation(summary = "Tipos de recebível suportados e suas taxas")
    fun types(): List<ReceivableTypeResponse> =
        ReceivableType.entries.map { ReceivableTypeResponse.of(resolver.resolve(it), pricingProperties.baseMonthlyRate) }
}
