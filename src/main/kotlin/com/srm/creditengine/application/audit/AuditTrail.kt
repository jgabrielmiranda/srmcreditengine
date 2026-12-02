package com.srm.creditengine.application.audit

import com.fasterxml.jackson.databind.JsonNode
import java.time.Instant
import java.util.UUID

enum class AuditEventType {
    RECEIVABLE_REGISTERED,
    RECEIVABLE_SETTLED,
}

data class AuditEventView(
    val id: UUID,
    val receivableId: UUID,
    val eventType: AuditEventType,
    /** Snapshot dos valores no momento do evento (formato livre, versionável). */
    val payload: JsonNode,
    val idempotencyKey: String?,
    val correlationId: String?,
    val occurredAt: Instant,
)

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
