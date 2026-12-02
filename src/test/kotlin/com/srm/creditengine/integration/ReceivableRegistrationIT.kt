package com.srm.creditengine.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.LocalDate
import java.util.UUID

class ReceivableRegistrationIT : IntegrationTest() {
    private fun payload(
        document: String,
        face: String = "1000.00",
    ) = """
        {"type":"DUPLICATA_MERCANTIL","documentNumber":"$document","assignorName":"Cedente SA",
         "assignorDocument":"12.345.678/0001-90","debtorName":"Sacado Ltda","debtorDocument":"98765432000110",
         "faceValue":"$face","dueDate":"${LocalDate.now().plusMonths(2)}"}
        """.trimIndent()

    private fun register(
        key: String,
        body: String,
    ) = mockMvc.post("/api/v1/receivables") {
        contentType = MediaType.APPLICATION_JSON
        header("Idempotency-Key", key)
        content = body
    }

    private fun countByDocument(document: String) =
        jdbc.queryForObject(
            "SELECT count(*) FROM receivable WHERE document_number = ?",
            Long::class.java,
            document,
        )

    @Test
    fun `mesma chave e mesmo payload devolvem o mesmo recebivel e gravam uma unica linha`() {
        val doc = "DUP-${UUID.randomUUID()}".uppercase()
        val key = UUID.randomUUID().toString()

        val first = register(key, payload(doc)).andExpect { status { isCreated() } }.andReturn()
        val replay =
            register(key, payload(doc))
                .andExpect {
                    status { isCreated() }
                    header { string("Idempotent-Replayed", "true") }
                }.andReturn()

        val id = com.jayway.jsonpath.JsonPath.read<String>(first.response.contentAsString, "$.id")
        assertEquals(id, com.jayway.jsonpath.JsonPath.read<String>(replay.response.contentAsString, "$.id"))
        assertEquals(1L, countByDocument(doc))

        mockMvc.get("/api/v1/receivables/$id/audit-trail").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(1) }
            jsonPath("$[0].eventType") { value("RECEIVABLE_REGISTERED") }
            jsonPath("$[0].idempotencyKey") { value(key) }
            jsonPath("$[0].payload.faceValue") { value("1000.00") }
        }
    }

    @Test
    fun `mesma chave com payload diferente responde 422`() {
        val doc = "DUP-${UUID.randomUUID()}".uppercase()
        val key = UUID.randomUUID().toString()
        register(key, payload(doc)).andExpect { status { isCreated() } }

        register(key, payload(doc, face = "2000.00")).andExpect {
            status { isUnprocessableEntity() }
            jsonPath("$.code") { value("IDEMPOTENCY_KEY_REUSED") }
        }
    }

    @Test
    fun `mesmo titulo com outra chave responde 409 pela chave natural`() {
        val doc = "DUP-${UUID.randomUUID()}".uppercase()
        register(UUID.randomUUID().toString(), payload(doc)).andExpect { status { isCreated() } }

        register(UUID.randomUUID().toString(), payload(doc)).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("DUPLICATE_RECEIVABLE") }
        }
        assertEquals(1L, countByDocument(doc))
    }

    @Test
    fun `falha de negocio libera a chave e o retry corrigido funciona`() {
        val key = UUID.randomUUID().toString()
        val doc = "DUP-${UUID.randomUUID()}".uppercase()
        val past = payload(doc).replace(Regex("\"dueDate\":\"[^\"]+\""), "\"dueDate\":\"2020-01-01\"")

        register(key, past).andExpect { status { isUnprocessableEntity() } }
        // Payload diferente com a mesma chave é aceito porque a chave foi liberada após a falha.
        register(key, payload(doc)).andExpect { status { isCreated() } }
    }

    @Test
    fun `sem Idempotency-Key responde 400 MISSING_HEADER`() {
        mockMvc
            .post("/api/v1/receivables") {
                contentType = MediaType.APPLICATION_JSON
                content = payload("X-1")
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("MISSING_HEADER") }
            }
    }

    @Test
    fun `dados do recebivel sao imutaveis no banco`() {
        val doc = "DUP-${UUID.randomUUID()}".uppercase()
        register(UUID.randomUUID().toString(), payload(doc)).andExpect { status { isCreated() } }

        org.junit.jupiter.api.assertThrows<org.springframework.dao.DataIntegrityViolationException> {
            jdbc.update("UPDATE receivable SET face_value = 1 WHERE document_number = ?", doc)
        }
        org.junit.jupiter.api.assertThrows<org.springframework.dao.DataIntegrityViolationException> {
            jdbc.update("DELETE FROM receivable WHERE document_number = ?", doc)
        }
    }

    @Test
    fun `consulta paginada filtra por cedente e tipo`() {
        val doc = "DUP-${UUID.randomUUID()}".uppercase()
        register(UUID.randomUUID().toString(), payload(doc)).andExpect { status { isCreated() } }

        mockMvc.get("/api/v1/receivables?assignor=12345678&type=DUPLICATA_MERCANTIL&page=0&size=5").andExpect {
            status { isOk() }
            jsonPath("$.size") { value(5) }
            jsonPath("$.content[0].assignorDocument") { value("12345678000190") }
        }
    }
}
