package com.srm.creditengine.application.receivable

import com.srm.creditengine.application.audit.AuditEventType
import com.srm.creditengine.application.audit.AuditTrail
import com.srm.creditengine.application.idempotency.IdempotencyService
import com.srm.creditengine.application.idempotency.IdempotentResult
import com.srm.creditengine.application.shared.BusinessCalendar
import com.srm.creditengine.domain.money.MoneyPolicy
import com.srm.creditengine.domain.pricing.TermCalculator
import com.srm.creditengine.domain.receivable.ReceivableStatus
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.domain.shared.DuplicateReceivableException
import com.srm.creditengine.domain.shared.InvalidPricingInputException
import com.srm.creditengine.infrastructure.persistence.ReceivableEntity
import com.srm.creditengine.infrastructure.persistence.ReceivableRepository
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Comando normalizado: é também a base do hash de idempotência (mesmo título => mesmo hash). */
data class RegisterReceivableCommand(
    val type: ReceivableType,
    val documentNumber: String,
    val assignorName: String,
    val assignorDocument: String,
    val debtorName: String,
    val debtorDocument: String,
    val faceValue: BigDecimal,
    val dueDate: LocalDate,
) {
    companion object {
        fun normalized(
            type: ReceivableType,
            documentNumber: String,
            assignorName: String,
            assignorDocument: String,
            debtorName: String,
            debtorDocument: String,
            faceValue: BigDecimal,
            dueDate: LocalDate,
        ): RegisterReceivableCommand {
            if (!MoneyPolicy.hasMonetaryScale(
                    faceValue,
                )
            ) {
                throw InvalidPricingInputException("Valor de face deve ter no máximo 2 casas decimais")
            }
            return RegisterReceivableCommand(
                type = type,
                documentNumber = documentNumber.trim().uppercase(),
                assignorName = assignorName.trim(),
                assignorDocument = assignorDocument.filter(Char::isDigit),
                debtorName = debtorName.trim(),
                debtorDocument = debtorDocument.filter(Char::isDigit),
                faceValue = MoneyPolicy.round(faceValue),
                dueDate = dueDate,
            )
        }
    }
}

data class ReceivableView(
    val id: UUID,
    val type: ReceivableType,
    val documentNumber: String,
    val assignorName: String,
    val assignorDocument: String,
    val debtorName: String,
    val debtorDocument: String,
    val faceValue: BigDecimal,
    val dueDate: LocalDate,
    val status: ReceivableStatus,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    companion object {
        fun of(e: ReceivableEntity) =
            ReceivableView(
                id = e.getId(),
                type = e.type,
                documentNumber = e.documentNumber,
                assignorName = e.assignorName,
                assignorDocument = e.assignorDocument,
                debtorName = e.debtorName,
                debtorDocument = e.debtorDocument,
                faceValue = e.faceValue,
                dueDate = e.dueDate,
                status = e.status,
                createdAt = e.createdAt,
                updatedAt = e.updatedAt,
            )
    }
}

@Service
class ReceivableRegistrationService(
    private val repository: ReceivableRepository,
    private val idempotency: IdempotencyService,
    private val auditTrail: AuditTrail,
    private val calendar: BusinessCalendar,
) {
    fun register(
        command: RegisterReceivableCommand,
        idempotencyKey: String,
    ): IdempotentResult<ReceivableView> =
        idempotency.execute(idempotencyKey, SCOPE, command, ReceivableView::class.java, { it.id }) {
            // Valida que o título ainda tem prazo a decorrer (mesma regra usada na precificação).
            TermCalculator.monthsBetween(calendar.today(), command.dueDate)
            if (repository.existsByTypeAndDocumentNumberAndAssignorDocument(
                    command.type,
                    command.documentNumber,
                    command.assignorDocument,
                )
            ) {
                throw DuplicateReceivableException(
                    "Recebível ${command.type} nº ${command.documentNumber} do cedente ${command.assignorDocument} já foi cadastrado",
                )
            }
            val now = calendar.now()
            val entity =
                repository.saveAndFlush(
                    ReceivableEntity(
                        id = UUID.randomUUID(),
                        type = command.type,
                        documentNumber = command.documentNumber,
                        assignorName = command.assignorName,
                        assignorDocument = command.assignorDocument,
                        debtorName = command.debtorName,
                        debtorDocument = command.debtorDocument,
                        faceValue = command.faceValue,
                        dueDate = command.dueDate,
                        createdAt = now,
                    ),
                )
            auditTrail.record(
                receivableId = entity.getId(),
                type = AuditEventType.RECEIVABLE_REGISTERED,
                payload =
                    mapOf(
                        "type" to command.type,
                        "documentNumber" to command.documentNumber,
                        "assignorDocument" to command.assignorDocument,
                        "debtorDocument" to command.debtorDocument,
                        "faceValue" to command.faceValue,
                        "dueDate" to command.dueDate,
                    ),
                idempotencyKey = idempotencyKey,
                occurredAt = now,
            )
            ReceivableView.of(entity)
        }

    companion object {
        const val SCOPE = "POST /api/v1/receivables"
    }
}
