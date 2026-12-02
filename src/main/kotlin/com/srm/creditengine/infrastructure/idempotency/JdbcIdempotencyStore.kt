package com.srm.creditengine.infrastructure.idempotency

import com.srm.creditengine.application.idempotency.IdempotencyClaim
import com.srm.creditengine.application.idempotency.IdempotencyStore
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Repository
class JdbcIdempotencyStore(
    private val jdbc: JdbcTemplate,
) : IdempotencyStore {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    override fun claim(
        key: String,
        scope: String,
        requestHash: String,
        now: Instant,
        staleBefore: Instant,
    ): IdempotencyClaim {
        val inserted =
            jdbc.update(
                """
                INSERT INTO idempotency_record (idempotency_key, scope, request_hash, status, created_at, updated_at)
                VALUES (?, ?, ?, 'IN_PROGRESS', ?, ?)
                ON CONFLICT (idempotency_key) DO NOTHING
                """.trimIndent(),
                key,
                scope,
                requestHash,
                Timestamp.from(now),
                Timestamp.from(now),
            )
        if (inserted == 1) return IdempotencyClaim.Acquired

        val existing =
            jdbc
                .query(
                    """
                    SELECT scope, request_hash, status, response_body::text AS body, updated_at
                      FROM idempotency_record
                     WHERE idempotency_key = ?
                    """.trimIndent(),
                    { rs, _ ->
                        Existing(
                            scope = rs.getString("scope"),
                            requestHash = rs.getString("request_hash"),
                            status = rs.getString("status"),
                            body = rs.getString("body"),
                            updatedAt = rs.getTimestamp("updated_at"),
                        )
                    },
                    key,
                ).firstOrNull()
                // Liberada entre o INSERT e o SELECT (a outra requisição falhou): o cliente pode tentar de novo.
                ?: return IdempotencyClaim.InProgress

        if (existing.scope != scope || existing.requestHash != requestHash) return IdempotencyClaim.PayloadMismatch
        if (existing.status == "COMPLETED") return IdempotencyClaim.Completed(existing.body!!)

        // IN_PROGRESS órfão (processo morreu no meio): retoma com compare-and-set no updated_at.
        if (existing.updatedAt.toInstant().isBefore(staleBefore)) {
            val taken =
                jdbc.update(
                    "UPDATE idempotency_record SET updated_at = ? WHERE idempotency_key = ? AND status = 'IN_PROGRESS' AND updated_at = ?",
                    Timestamp.from(now),
                    key,
                    existing.updatedAt,
                )
            if (taken == 1) return IdempotencyClaim.Acquired
        }
        return IdempotencyClaim.InProgress
    }

    override fun complete(
        key: String,
        responseBody: String,
        resourceId: UUID?,
        now: Instant,
    ) {
        val updated =
            jdbc.update(
                """
                UPDATE idempotency_record
                   SET status = 'COMPLETED', response_body = ?::jsonb, resource_id = ?, updated_at = ?
                 WHERE idempotency_key = ? AND status = 'IN_PROGRESS'
                """.trimIndent(),
                responseBody,
                resourceId,
                Timestamp.from(now),
                key,
            )
        check(updated == 1) { "Registro de idempotência '$key' não estava IN_PROGRESS ao concluir" }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    override fun release(key: String) {
        jdbc.update("DELETE FROM idempotency_record WHERE idempotency_key = ? AND status = 'IN_PROGRESS'", key)
    }

    private data class Existing(
        val scope: String,
        val requestHash: String,
        val status: String,
        val body: String?,
        val updatedAt: Timestamp,
    )
}
