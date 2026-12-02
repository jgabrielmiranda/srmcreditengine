package com.srm.creditengine.application.idempotency

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.srm.creditengine.application.shared.BusinessCalendar
import com.srm.creditengine.domain.shared.IdempotencyKeyReusedException
import com.srm.creditengine.domain.shared.RequestInProgressException
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

class IdempotencyServiceTest {
    data class Command(
        val value: String,
    )

    data class Response(
        val id: UUID,
        val value: String,
    )

    private val store = mockk<IdempotencyStore>(relaxed = true)
    private val tx =
        mockk<TransactionTemplate> {
            every { execute(any<TransactionCallback<Any>>()) } answers {
                firstArg<TransactionCallback<Any>>().doInTransaction(mockk(relaxed = true))
            }
        }
    private val mapper = jacksonObjectMapper()
    private val calendar = BusinessCalendar(Clock.fixed(Instant.parse("2026-12-02T12:00:00Z"), ZoneOffset.UTC), ZoneId.of("UTC"))
    private val service = IdempotencyService(store, mapper, tx, calendar)

    private fun run(
        command: Command,
        action: () -> Response,
    ) = service.execute("key-12345", "scope", command, Response::class.java, { it.id }, action)

    @Test
    fun `primeira execucao roda a acao e conclui o registro na mesma transacao`() {
        every { store.claim(any(), any(), any(), any(), any()) } returns IdempotencyClaim.Acquired
        val body = slot<String>()
        val id = UUID.randomUUID()

        val result = run(Command("a")) { Response(id, "a") }

        assertFalse(result.replayed)
        verify { store.complete("key-12345", capture(body), id, any()) }
        assertEquals(Response(id, "a"), mapper.readValue(body.captured, Response::class.java))
    }

    @Test
    fun `chave ja concluida devolve a resposta original sem reexecutar`() {
        val original = Response(UUID.randomUUID(), "a")
        every { store.claim(any(), any(), any(), any(), any()) } returns IdempotencyClaim.Completed(mapper.writeValueAsString(original))
        var executed = false

        val result = run(Command("a")) { Response(UUID.randomUUID(), "a").also { executed = true } }

        assertTrue(result.replayed)
        assertEquals(original, result.body)
        assertFalse(executed)
    }

    @Test
    fun `mesmo payload gera o mesmo hash, payload diferente gera outro`() {
        val hashes = mutableListOf<String>()
        every { store.claim(any(), any(), capture(hashes), any(), any()) } returns IdempotencyClaim.Acquired
        run(Command("a")) { Response(UUID.randomUUID(), "a") }
        run(Command("a")) { Response(UUID.randomUUID(), "a") }
        run(Command("b")) { Response(UUID.randomUUID(), "b") }

        assertEquals(hashes[0], hashes[1])
        assertTrue(hashes[0] != hashes[2])
    }

    @Test
    fun `payload diferente com a mesma chave e rejeitado`() {
        every { store.claim(any(), any(), any(), any(), any()) } returns IdempotencyClaim.PayloadMismatch
        assertThrows<IdempotencyKeyReusedException> { run(Command("b")) { error("não deveria executar") } }
    }

    @Test
    fun `chave em processamento e rejeitada`() {
        every { store.claim(any(), any(), any(), any(), any()) } returns IdempotencyClaim.InProgress
        assertThrows<RequestInProgressException> { run(Command("a")) { error("não deveria executar") } }
    }

    @Test
    fun `falha na acao libera a chave para o retry e propaga o erro`() {
        every { store.claim(any(), any(), any(), any(), any()) } returns IdempotencyClaim.Acquired

        assertThrows<IllegalStateException> { run(Command("a")) { throw IllegalStateException("falhou") } }

        verify { store.release("key-12345") }
        verify(exactly = 0) { store.complete(any(), any(), any(), any()) }
    }
}
