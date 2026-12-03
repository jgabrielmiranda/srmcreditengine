package com.srm.creditengine.application.receivable

import com.srm.creditengine.application.audit.AuditEventType
import com.srm.creditengine.application.audit.AuditTrail
import com.srm.creditengine.application.idempotency.IdempotencyService
import com.srm.creditengine.application.idempotency.IdempotentResult
import com.srm.creditengine.application.shared.BusinessCalendar
import com.srm.creditengine.domain.pricing.TermCalculator
import com.srm.creditengine.domain.shared.DuplicateReceivableException
import com.srm.creditengine.infrastructure.persistence.ReceivableEntity
import com.srm.creditengine.infrastructure.persistence.ReceivableRepository
import org.springframework.stereotype.Service
import java.util.UUID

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
