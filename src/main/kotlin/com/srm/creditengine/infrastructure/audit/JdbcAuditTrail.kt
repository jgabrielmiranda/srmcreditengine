package com.srm.creditengine.infrastructure.audit

import com.fasterxml.jackson.databind.ObjectMapper
import com.srm.creditengine.application.audit.AuditEventType
import com.srm.creditengine.application.audit.AuditEventView
import com.srm.creditengine.application.audit.AuditTrail
import com.srm.creditengine.infrastructure.web.CorrelationIdFilter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Repository
class JdbcAuditTrail(
    private val jdbc: JdbcTemplate,
    private val objectMapper: ObjectMapper,
) : AuditTrail {
    /** MANDATORY: auditar fora de uma transação de negócio é erro de programação. */
    @Transactional(propagation = Propagation.MANDATORY)
    override fun record(
        receivableId: UUID,
        type: AuditEventType,
        payload: Map<String, Any?>,
        idempotencyKey: String?,
        occurredAt: Instant,
    ) {
        jdbc.update(
            """
            INSERT INTO receivable_audit_event (id, receivable_id, event_type, payload, idempotency_key, correlation_id, occurred_at)
            VALUES (?, ?, ?, ?::jsonb, ?, ?, ?)
            """.trimIndent(),
            UUID.randomUUID(),
            receivableId,
            type.name,
            objectMapper.writeValueAsString(payload),
            idempotencyKey,
            CorrelationIdFilter.current(),
            Timestamp.from(occurredAt),
        )
    }

    @Transactional(readOnly = true)
    override fun findByReceivable(receivableId: UUID): List<AuditEventView> =
        jdbc.query(
            """
            SELECT id, receivable_id, event_type, payload::text AS payload, idempotency_key, correlation_id, occurred_at
              FROM receivable_audit_event
             WHERE receivable_id = ?
             ORDER BY occurred_at, id
            """.trimIndent(),
            { rs, _ ->
                AuditEventView(
                    id = rs.getObject("id", UUID::class.java),
                    receivableId = rs.getObject("receivable_id", UUID::class.java),
                    eventType = AuditEventType.valueOf(rs.getString("event_type")),
                    payload = objectMapper.readTree(rs.getString("payload")),
                    idempotencyKey = rs.getString("idempotency_key"),
                    correlationId = rs.getString("correlation_id"),
                    occurredAt = rs.getTimestamp("occurred_at").toInstant(),
                )
            },
            receivableId,
        )
}
