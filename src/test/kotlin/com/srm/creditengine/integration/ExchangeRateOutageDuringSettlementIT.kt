package com.srm.creditengine.integration

import com.jayway.jsonpath.JsonPath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.post
import java.time.LocalDate
import java.util.UUID

/**
 * "O que acontece se o provedor de taxa cai no meio de uma liquidação?"
 * Cenário: toda cotação armazenada está vencida (idade máxima zero) e o provedor sempre falha.
 */
@TestPropertySource(properties = ["fx.max-stale-rate-age=PT0S", "fx.external.mock.failure-rate=1.0"])
class ExchangeRateOutageDuringSettlementIT : IntegrationTest() {
    @Test
    fun `provedor fora do ar - 503 e nada e gravado, e o retry com a mesma chave e possivel`() {
        val created =
            mockMvc
                .post("/api/v1/receivables") {
                    contentType = MediaType.APPLICATION_JSON
                    header("Idempotency-Key", UUID.randomUUID().toString())
                    content =
                        """
                        {"type":"CHEQUE_PRE_DATADO","documentNumber":"CH-${UUID.randomUUID()}","assignorName":"Cedente",
                         "assignorDocument":"12345678901","debtorName":"Sacado","debtorDocument":"10987654321",
                         "faceValue":"5000.00","dueDate":"${LocalDate.now().plusMonths(1)}"}
                        """.trimIndent()
                }.andReturn()
        val id = JsonPath.read<String>(created.response.contentAsString, "$.id")
        val key = UUID.randomUUID().toString()

        mockMvc
            .post("/api/v1/receivables/$id/settlements") {
                contentType = MediaType.APPLICATION_JSON
                header("Idempotency-Key", key)
                content = """{"paymentCurrency":"USD"}"""
            }.andExpect {
                status { isServiceUnavailable() }
                jsonPath("$.code") { value("FX_RATE_UNAVAILABLE") }
            }

        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM settlement WHERE receivable_id = ?::uuid", Long::class.java, id))
        assertEquals("PENDING", jdbc.queryForObject("SELECT status FROM receivable WHERE id = ?::uuid", String::class.java, id))
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM idempotency_record WHERE idempotency_key = ?", Long::class.java, key))

        // BRL não depende de câmbio: a mesma chave, já liberada, liquida normalmente.
        mockMvc
            .post("/api/v1/receivables/$id/settlements") {
                contentType = MediaType.APPLICATION_JSON
                header("Idempotency-Key", key)
                content = """{"paymentCurrency":"BRL"}"""
            }.andExpect { status { isCreated() } }
    }
}
