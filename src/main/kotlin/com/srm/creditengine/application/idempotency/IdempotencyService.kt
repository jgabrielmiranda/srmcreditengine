package com.srm.creditengine.application.idempotency

import com.fasterxml.jackson.databind.ObjectMapper
import com.srm.creditengine.application.shared.BusinessCalendar
import com.srm.creditengine.domain.shared.IdempotencyKeyReusedException
import com.srm.creditengine.domain.shared.RequestInProgressException
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import java.util.UUID

sealed interface IdempotencyClaim {
    data object Acquired : IdempotencyClaim

    data object InProgress : IdempotencyClaim

    data object PayloadMismatch : IdempotencyClaim

    data class Completed(
        val responseBody: String,
    ) : IdempotencyClaim
}

/** Persistência do registro de idempotência (implementação em SQL nativo: precisa de INSERT ... ON CONFLICT). */
interface IdempotencyStore {
    /** Executa em transação própria (autocommit): o "claim" precisa ser visível para requisições concorrentes. */
    fun claim(
        key: String,
        scope: String,
        requestHash: String,
        now: Instant,
        staleBefore: Instant,
    ): IdempotencyClaim

    /** Executa na transação da operação de negócio: commit da operação e do registro são atômicos. */
    fun complete(
        key: String,
        responseBody: String,
        resourceId: UUID?,
        now: Instant,
    )

    fun release(key: String)
}

data class IdempotentResult<T>(
    val body: T,
    val replayed: Boolean,
)

/**
 * Idempotência por Idempotency-Key (complementa a chave natural no banco).
 *
 * 1. claim: INSERT ... ON CONFLICT DO NOTHING. Só uma requisição "ganha" a chave.
 * 2. Mesma chave + mesmo payload já concluído -> devolve a resposta original (replay), sem reexecutar.
 *    Mesma chave + payload diferente -> 422. Mesma chave ainda em execução -> 409 (o cliente tenta de novo).
 * 3. A operação e o "complete" rodam na MESMA transação: ou ambos persistem, ou nenhum.
 * 4. Em falha, a chave é liberada para que o retry do cliente reexecute.
 *    Um IN_PROGRESS órfão (processo caiu) é retomado após [staleAfter].
 */
@Service
class IdempotencyService(
    private val store: IdempotencyStore,
    private val objectMapper: ObjectMapper,
    private val transactionTemplate: TransactionTemplate,
    private val calendar: BusinessCalendar,
) {
    fun <T : Any> execute(
        key: String,
        scope: String,
        request: Any,
        responseType: Class<T>,
        resourceId: (T) -> UUID?,
        action: () -> T,
    ): IdempotentResult<T> {
        val now = calendar.now()
        when (val claim = store.claim(key, scope, hash(scope, request), now, now.minus(STALE_AFTER))) {
            IdempotencyClaim.Acquired -> Unit
            IdempotencyClaim.InProgress -> throw RequestInProgressException(key)
            IdempotencyClaim.PayloadMismatch -> throw IdempotencyKeyReusedException(key)
            is IdempotencyClaim.Completed -> return IdempotentResult(
                objectMapper.readValue(claim.responseBody, responseType),
                replayed = true,
            )
        }
        try {
            return transactionTemplate.execute {
                val result = action()
                store.complete(key, objectMapper.writeValueAsString(result), resourceId(result), calendar.now())
                IdempotentResult(result, replayed = false)
            }!!
        } catch (ex: Exception) {
            store.release(key)
            throw ex
        }
    }

    private fun hash(
        scope: String,
        request: Any,
    ): String {
        // O request é um comando já normalizado (data class com valores em escala canônica):
        // a ordem dos campos é a da declaração, logo a serialização é determinística.
        val canonical = scope + "\n" + objectMapper.writeValueAsString(request)
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8)))
    }

    companion object {
        val STALE_AFTER: Duration = Duration.ofMinutes(2)
    }
}
