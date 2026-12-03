package com.srm.creditengine.application.exchange

import org.springframework.boot.context.properties.ConfigurationProperties
import java.math.BigDecimal
import java.time.Duration

@ConfigurationProperties("fx")
data class ExchangeRateProperties(
    /** Idade máxima de uma cotação armazenada para ainda ser usada numa liquidação. */
    val maxStaleRateAge: Duration,
    val external: External,
) {
    data class External(
        val enabled: Boolean,
        val mock: Mock,
    )

    data class Mock(
        val rate: BigDecimal,
        val latency: Duration,
        val failureRate: Double,
    )
}
