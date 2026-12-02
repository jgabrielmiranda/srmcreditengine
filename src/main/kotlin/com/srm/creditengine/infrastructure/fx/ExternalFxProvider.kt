package com.srm.creditengine.infrastructure.fx

import com.srm.creditengine.application.fx.ExternalFxQuote
import com.srm.creditengine.application.fx.ExternalFxRateProvider
import com.srm.creditengine.application.fx.FxProperties
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.github.resilience4j.retry.Retry
import io.github.resilience4j.retry.RetryRegistry
import io.github.resilience4j.timelimiter.TimeLimiterRegistry
import jakarta.annotation.PreDestroy
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ThreadLocalRandom
import java.util.function.Supplier

/**
 * Simula um provedor de mercado (ex.: PTAX/Bloomberg). Latência e taxa de falha são configuráveis
 * (`fx.external.mock.*`) para exercitar timeout, retry e circuit breaker localmente.
 */
@Component
@ConditionalOnProperty(prefix = "fx.external", name = ["enabled"], havingValue = "true")
class MockExternalFxClient(
    private val properties: FxProperties,
    private val clock: Clock,
) {
    fun fetchUsdBrl(): ExternalFxQuote {
        val mock = properties.external.mock
        Thread.sleep(mock.latency.toMillis())
        if (ThreadLocalRandom.current().nextDouble() < mock.failureRate) {
            throw IllegalStateException("Provedor de câmbio indisponível (falha simulada)")
        }
        return ExternalFxQuote(rate = mock.rate, quotedAt = clock.instant())
    }
}

/** Envolve o cliente externo com timeout (TimeLimiter), circuit breaker e retry (de fora para dentro: retry > CB > timeout). */
@Component
@ConditionalOnProperty(prefix = "fx.external", name = ["enabled"], havingValue = "true")
class ResilientExternalFxRateProvider(
    private val client: MockExternalFxClient,
    circuitBreakers: CircuitBreakerRegistry,
    retries: RetryRegistry,
    timeLimiters: TimeLimiterRegistry,
) : ExternalFxRateProvider {
    private val circuitBreaker = circuitBreakers.circuitBreaker(INSTANCE)
    private val retry = retries.retry(INSTANCE)
    private val timeLimiter = timeLimiters.timeLimiter(INSTANCE)
    private val executor = Executors.newVirtualThreadPerTaskExecutor()

    override fun fetchUsdBrl(): ExternalFxQuote {
        val withTimeout =
            Supplier {
                timeLimiter.executeFutureSupplier { CompletableFuture.supplyAsync({ client.fetchUsdBrl() }, executor) }
            }
        val withCircuitBreaker = CircuitBreaker.decorateSupplier(circuitBreaker, withTimeout)
        return Retry.decorateSupplier(retry, withCircuitBreaker).get()
    }

    @PreDestroy
    fun shutdown() = executor.close()

    companion object {
        const val INSTANCE = "fxProvider"
    }
}
