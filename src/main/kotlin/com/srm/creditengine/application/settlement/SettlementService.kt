package com.srm.creditengine.application.settlement

import com.srm.creditengine.application.audit.AuditEventType
import com.srm.creditengine.application.audit.AuditTrail
import com.srm.creditengine.application.exchange.SettlementExchangeRateResolver
import com.srm.creditengine.application.idempotency.IdempotencyService
import com.srm.creditengine.application.idempotency.IdempotentResult
import com.srm.creditengine.application.pricing.ReceivablePricer
import com.srm.creditengine.application.shared.BusinessCalendar
import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.receivable.ReceivableStatus
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.domain.shared.ReceivableAlreadySettledException
import com.srm.creditengine.domain.shared.ResourceNotFoundException
import com.srm.creditengine.infrastructure.persistence.ReceivableRepository
import com.srm.creditengine.infrastructure.persistence.SettlementEntity
import com.srm.creditengine.infrastructure.persistence.SettlementRepository
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class SettleCommand(
    val receivableId: UUID,
    val paymentCurrency: Currency,
)

data class SettlementView(
    val id: UUID,
    val receivableId: UUID,
    val receivableType: ReceivableType,
    val assignorName: String,
    val assignorDocument: String,
    val operationDate: LocalDate,
    val dueDate: LocalDate,
    val termMonths: Int,
    val faceValue: BigDecimal,
    val baseMonthlyRate: BigDecimal,
    val monthlySpread: BigDecimal,
    val monthlyRate: BigDecimal,
    val presentValueBrl: BigDecimal,
    val discountBrl: BigDecimal,
    val paymentCurrency: Currency,
    val paymentAmount: BigDecimal,
    val fxRateId: UUID?,
    val fxRate: BigDecimal?,
    val fxRateEffectiveAt: Instant?,
    val idempotencyKey: String,
    val settledAt: Instant,
) {
    companion object {
        fun of(s: SettlementEntity) =
            SettlementView(
                s.getId(), s.receivableId, s.receivableType, s.assignorName, s.assignorDocument, s.operationDate, s.dueDate,
                s.termMonths, s.faceValue, s.baseMonthlyRate, s.monthlySpread, s.monthlyRate, s.presentValueBrl, s.discountBrl,
                s.paymentCurrency, s.paymentAmount, s.exchangeRateId, s.exchangeRate, s.exchangeRateEffectiveAt,
                s.idempotencyKey, s.settledAt,
            )
    }
}

/**
 * Liquidação (pagamento ao cedente). Tudo numa única transação ACID:
 * status do recebível + registro imutável da liquidação + evento de auditoria + conclusão da idempotência.
 *
 * Concorrência: duas liquidações do mesmo recebível com chaves diferentes disputam o UPDATE com
 * `version` (optimistic locking). A perdedora recebe 409 CONCURRENT_MODIFICATION (ou ALREADY_SETTLED se
 * leu o estado já liquidado). A constraint única em settlement.receivable_id é a última barreira.
 */
@Service
class SettlementService(
    private val receivables: ReceivableRepository,
    private val settlements: SettlementRepository,
    private val pricer: ReceivablePricer,
    private val exchangeRateResolver: SettlementExchangeRateResolver,
    private val idempotency: IdempotencyService,
    private val auditTrail: AuditTrail,
    private val calendar: BusinessCalendar,
    private val meterRegistry: MeterRegistry,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun settle(
        command: SettleCommand,
        idempotencyKey: String,
    ): IdempotentResult<SettlementView> {
        val result =
            idempotency.execute(idempotencyKey, SCOPE, command, SettlementView::class.java, { it.id }) {
                doSettle(command, idempotencyKey)
            }
        if (!result.replayed) {
            // Fora da transação: só conta liquidação efetivamente commitada.
            meterRegistry
                .counter(
                    "credit.engine.settlements",
                    "currency",
                    result.body.paymentCurrency.name,
                    "type",
                    result.body.receivableType.name,
                ).increment()
            log.info(
                "Liquidação {} do recebível {}: {} {} (VP BRL {})",
                result.body.id,
                result.body.receivableId,
                result.body.paymentCurrency,
                result.body.paymentAmount,
                result.body.presentValueBrl,
            )
        }
        return result
    }

    @Transactional(readOnly = true)
    fun findByReceivable(receivableId: UUID): SettlementView {
        if (!receivables.existsById(receivableId)) throw ResourceNotFoundException("Recebível", receivableId)
        return settlements.findByReceivableId(receivableId)?.let(SettlementView::of)
            ?: throw ResourceNotFoundException("Liquidação do recebível", receivableId)
    }

    private fun doSettle(
        command: SettleCommand,
        idempotencyKey: String,
    ): SettlementView {
        val receivable =
            receivables.findById(command.receivableId).orElseThrow { ResourceNotFoundException("Recebível", command.receivableId) }
        if (receivable.status == ReceivableStatus.SETTLED) throw ReceivableAlreadySettledException(receivable.getId())

        val exchangeRate = if (command.paymentCurrency == Currency.USD) exchangeRateResolver.resolveUsdBrl() else null
        val now = calendar.now()
        val priced =
            pricer.price(receivable.type, receivable.faceValue, calendar.today(), receivable.dueDate, command.paymentCurrency, exchangeRate)

        receivable.markSettled(now)
        // flush imediato: o UPDATE ... WHERE version = ? acontece aqui; concorrente perde antes de gravar a liquidação.
        receivables.saveAndFlush(receivable)

        val settlement =
            settlements.saveAndFlush(
                SettlementEntity(
                    id = UUID.randomUUID(),
                    receivableId = receivable.getId(),
                    receivableType = receivable.type,
                    assignorName = receivable.assignorName,
                    assignorDocument = receivable.assignorDocument,
                    operationDate = priced.operationDate,
                    dueDate = priced.dueDate,
                    termMonths = priced.quote.termMonths,
                    faceValue = priced.quote.faceValue,
                    baseMonthlyRate = priced.quote.baseMonthlyRate,
                    monthlySpread = priced.quote.monthlySpread,
                    monthlyRate = priced.quote.monthlyRate,
                    presentValueBrl = priced.quote.presentValue,
                    discountBrl = priced.quote.discount,
                    paymentCurrency = priced.paymentCurrency,
                    paymentAmount = priced.paymentAmount,
                    exchangeRateId = priced.exchangeRate?.id,
                    exchangeRate = priced.exchangeRate?.rate,
                    exchangeRateEffectiveAt = priced.exchangeRate?.effectiveAt,
                    idempotencyKey = idempotencyKey,
                    settledAt = now,
                ),
            )
        val view = SettlementView.of(settlement)
        auditTrail.record(
            receivableId = receivable.getId(),
            type = AuditEventType.RECEIVABLE_SETTLED,
            payload =
                mapOf(
                    "settlementId" to view.id,
                    "termMonths" to view.termMonths,
                    "monthlyRate" to view.monthlyRate,
                    "presentValueBrl" to view.presentValueBrl,
                    "discountBrl" to view.discountBrl,
                    "paymentCurrency" to view.paymentCurrency,
                    "paymentAmount" to view.paymentAmount,
                    "fxRateId" to view.fxRateId,
                    "fxRate" to view.fxRate,
                    "fxRateEffectiveAt" to view.fxRateEffectiveAt,
                ),
            idempotencyKey = idempotencyKey,
            occurredAt = now,
        )
        return view
    }

    companion object {
        const val SCOPE = "POST /api/v1/receivables/{id}/settlements"
    }
}
