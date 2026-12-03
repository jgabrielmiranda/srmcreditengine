package com.srm.creditengine.application.audit

import java.time.Instant
import java.util.UUID

enum class AuditEventType {
    RECEIVABLE_REGISTERED,
    RECEIVABLE_SETTLED,
}

/**
 * Trilha de auditoria append-only. O registro é gravado na MESMA transação da operação
 * auditada: não existe operação sem evento, nem evento de operação revertida.
 */
interface AuditTrail {
    fun record(
        receivableId: UUID,
        type: AuditEventType,
        payload: Map<String, Any?>,
        idempotencyKey: String?,
        occurredAt: Instant,
    )

    fun findByReceivable(receivableId: UUID): List<AuditEventView>
}
