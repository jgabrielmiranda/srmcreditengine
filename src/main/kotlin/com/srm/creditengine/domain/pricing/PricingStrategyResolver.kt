package com.srm.creditengine.domain.pricing

import com.srm.creditengine.domain.receivable.ReceivableType
import org.springframework.stereotype.Component

/** Seleciona a Strategy pelo tipo. Valida no startup que todo tipo tem exatamente uma regra. */
@Component
class PricingStrategyResolver(
    strategies: List<PricingStrategy>,
) {
    private val byType: Map<ReceivableType, PricingStrategy> = strategies.associateBy { it.type }

    init {
        check(byType.size == strategies.size) { "Mais de uma PricingStrategy para o mesmo tipo: ${strategies.map { it.type }}" }
        val missing = ReceivableType.entries - byType.keys
        check(missing.isEmpty()) { "Tipos de recebível sem PricingStrategy: $missing" }
    }

    fun resolve(type: ReceivableType): PricingStrategy = byType.getValue(type)

    fun all(): Collection<PricingStrategy> = byType.values
}
