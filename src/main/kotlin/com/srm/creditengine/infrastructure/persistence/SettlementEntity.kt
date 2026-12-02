package com.srm.creditengine.infrastructure.persistence

import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.receivable.ReceivableType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import org.springframework.data.jpa.repository.JpaRepository
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Registro imutável de liquidação (@Immutable aqui; trigger no banco). Não há operação de alteração. */
@Entity
@Immutable
@Table(name = "settlement")
class SettlementEntity(
    @Id private val id: UUID,
    @Column(name = "receivable_id") val receivableId: UUID,
    @Enumerated(EnumType.STRING) @Column(name = "receivable_type") val receivableType: ReceivableType,
    @Column(name = "assignor_name") val assignorName: String,
    @Column(name = "assignor_document") val assignorDocument: String,
    @Column(name = "operation_date") val operationDate: LocalDate,
    @Column(name = "due_date") val dueDate: LocalDate,
    @Column(name = "term_months") val termMonths: Int,
    @Column(name = "face_value", precision = 19, scale = 2) val faceValue: BigDecimal,
    @Column(name = "base_monthly_rate", precision = 12, scale = 6) val baseMonthlyRate: BigDecimal,
    @Column(name = "monthly_spread", precision = 12, scale = 6) val monthlySpread: BigDecimal,
    @Column(name = "monthly_rate", precision = 12, scale = 6) val monthlyRate: BigDecimal,
    @Column(name = "present_value_brl", precision = 19, scale = 2) val presentValueBrl: BigDecimal,
    @Column(name = "discount_brl", precision = 19, scale = 2) val discountBrl: BigDecimal,
    @Enumerated(EnumType.STRING) @Column(name = "payment_currency") val paymentCurrency: Currency,
    @Column(name = "payment_amount", precision = 19, scale = 2) val paymentAmount: BigDecimal,
    @Column(name = "fx_rate_id") val exchangeRateId: UUID?,
    @Column(name = "fx_rate", precision = 18, scale = 8) val exchangeRate: BigDecimal?,
    @Column(name = "fx_rate_effective_at") val exchangeRateEffectiveAt: Instant?,
    @Column(name = "idempotency_key") val idempotencyKey: String,
    @Column(name = "settled_at") val settledAt: Instant,
) : AssignedIdEntity() {
    override fun getId(): UUID = id
}

interface SettlementRepository : JpaRepository<SettlementEntity, UUID> {
    fun findByReceivableId(receivableId: UUID): SettlementEntity?
}
