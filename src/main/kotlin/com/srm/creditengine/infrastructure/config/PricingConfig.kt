package com.srm.creditengine.infrastructure.config

import com.srm.creditengine.domain.pricing.PricingEngine
import com.srm.creditengine.domain.pricing.PricingStrategyResolver
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.math.BigDecimal

@ConfigurationProperties("pricing")
data class PricingProperties(
    /** Taxa base mensal como fração decimal (0.01 = 1,00% a.m.). */
    val baseMonthlyRate: BigDecimal,
)

@Configuration
class PricingConfig {
    @Bean
    fun pricingEngine(
        resolver: PricingStrategyResolver,
        properties: PricingProperties,
    ): PricingEngine = PricingEngine(resolver, properties.baseMonthlyRate)
}
