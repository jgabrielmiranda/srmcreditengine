package com.srm.creditengine.integration

import com.jayway.jsonpath.JsonPath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SettlementIT : IntegrationTest() {
    private val assignor = "11222333000181"

    private fun registerReceivable(
        face: String = "100000.00",
        months: Long = 3,
    ): String {
        val body =
            """
            {"type":"DUPLICATA_MERCANTIL","documentNumber":"DM-${UUID.randomUUID()}","assignorName":"Cedente Liquidação SA",
             "assignorDocument":"$assignor","debtorName":"Sacado","debtorDocument":"98765432000110",
             "faceValue":"$face","dueDate":"${LocalDate.now().plusMonths(months)}"}
            """.trimIndent()
        val result =
            mockMvc
                .post("/api/v1/receivables") {
                    contentType = MediaType.APPLICATION_JSON
                    header("Idempotency-Key", UUID.randomUUID().toString())
                    content = body
                }.andExpect { status { isCreated() } }
                .andReturn()
        return JsonPath.read(result.response.contentAsString, "$.id")
    }

    private fun settle(
        id: String,
        currency: String,
        key: String = UUID.randomUUID().toString(),
    ) = mockMvc.post("/api/v1/receivables/$id/settlements") {
        contentType = MediaType.APPLICATION_JSON
        header("Idempotency-Key", key)
        content = """{"paymentCurrency":"$currency"}"""
    }

    private fun settlementCount(id: String) =
        jdbc.queryForObject("SELECT count(*) FROM settlement WHERE receivable_id = ?::uuid", Long::class.java, id)

    @Test
    fun `liquidacao em USD grava snapshot imutavel com a cotacao usada e evento de auditoria`() {
        val id = registerReceivable()

        settle(id, "USD").andExpect {
            status { isCreated() }
            jsonPath("$.paymentCurrency") { value("USD") }
            jsonPath("$.fxRate") { exists() }
            jsonPath("$.fxRateId") { exists() }
            jsonPath("$.presentValueBrl") { isString() }
        }

        mockMvc.get("/api/v1/receivables/$id").andExpect { jsonPath("$.status") { value("SETTLED") } }
        mockMvc.get("/api/v1/receivables/$id/audit-trail").andExpect {
            jsonPath("$.length()") { value(2) }
            jsonPath("$[1].eventType") { value("RECEIVABLE_SETTLED") }
            jsonPath("$[1].payload.fxRate") { exists() }
        }
        assertThrows<DataIntegrityViolationException> {
            jdbc.update("UPDATE settlement SET payment_amount = 1 WHERE receivable_id = ?::uuid", id)
        }
        assertThrows<DataIntegrityViolationException> {
            jdbc.update("UPDATE receivable SET status = 'PENDING' WHERE id = ?::uuid", id)
        }
    }

    @Test
    fun `retry com a mesma chave devolve a mesma liquidacao sem duplicar`() {
        val id = registerReceivable()
        val key = UUID.randomUUID().toString()

        val first = settle(id, "BRL", key).andExpect { status { isCreated() } }.andReturn()
        val retry =
            settle(id, "BRL", key)
                .andExpect {
                    status { isCreated() }
                    header { string("Idempotent-Replayed", "true") }
                }.andReturn()

        assertEquals(
            JsonPath.read<String>(first.response.contentAsString, "$.id"),
            JsonPath.read<String>(retry.response.contentAsString, "$.id"),
        )
        assertEquals(1L, settlementCount(id))
    }

    @Test
    fun `segunda liquidacao com outra chave responde 409 ALREADY_SETTLED`() {
        val id = registerReceivable()
        settle(id, "BRL").andExpect { status { isCreated() } }

        settle(id, "USD").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("ALREADY_SETTLED") }
        }
    }

    @Test
    fun `duas liquidacoes simultaneas do mesmo recebivel - apenas uma vence`() {
        val id = registerReceivable()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val futures =
            (1..2).map {
                pool.submit<Int> {
                    start.await()
                    settle(id, "BRL").andReturn().response.status
                }
            }
        start.countDown()
        val statuses = futures.map { it.get(30, TimeUnit.SECONDS) }.sorted()
        pool.shutdown()

        assertEquals(listOf(201, 409), statuses)
        assertEquals(1L, settlementCount(id))
        assertEquals(
            1L,
            jdbc.queryForObject(
                "SELECT count(*) FROM receivable_audit_event WHERE receivable_id = ?::uuid AND event_type = 'RECEIVABLE_SETTLED'",
                Long::class.java,
                id,
            ),
        )
    }

    @Test
    fun `extrato filtra por periodo, cedente e moeda com totais por moeda`() {
        val id = registerReceivable(face = "25000.00", months = 2)
        settle(id, "BRL").andExpect { status { isCreated() } }
        val today = LocalDate.now()

        mockMvc
            .get("/api/v1/settlements/statement?from=${today.minusDays(1)}&to=${today.plusDays(1)}&assignorDocument=$assignor&currency=BRL")
            .andExpect {
                status { isOk() }
                jsonPath("$.content[0].assignorDocument") { value(assignor) }
                jsonPath("$.content[0].paymentCurrency") { value("BRL") }
                jsonPath("$.totals[0].paymentCurrency") { value("BRL") }
            }
    }

    @Test
    fun `recebivel inexistente responde 404`() {
        settle(UUID.randomUUID().toString(), "BRL").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("RESOURCE_NOT_FOUND") }
        }
    }
}
