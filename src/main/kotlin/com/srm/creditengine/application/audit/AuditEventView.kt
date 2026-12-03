package com.srm.creditengine.application.audit

import com.fasterxml.jackson.databind.JsonNode
import java.time.Instant
import java.util.UUID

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
