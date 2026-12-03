package com.srm.creditengine.integration

import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.LocalDate

class ExchangeRateAndSimulationIT : IntegrationTest() {
    @Test
    fun `registra nova vigencia e ela passa a ser a cotacao vigente`() {
        mockMvc
            .post("/api/v1/exchange-rates") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"baseCurrency":"USD","quoteCurrency":"BRL","rate":"5.6000"}"""
            }.andExpect {
                status { isCreated() }
                header { string("Location", containsString("/api/v1/exchange-rates/")) }
                jsonPath("$.rate") { value("5.60000000") }
                jsonPath("$.source") { value("MANUAL") }
            }

        mockMvc.get("/api/v1/exchange-rates/current").andExpect {
            status { isOk() }
            jsonPath("$.rate") { value("5.60000000") }
        }
    }

    @Test
    fun `par nao suportado responde 422 em ProblemDetail com code estavel`() {
        mockMvc
            .post("/api/v1/exchange-rates") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"baseCurrency":"BRL","quoteCurrency":"USD","rate":"0.18"}"""
            }.andExpect {
                status { isUnprocessableEntity() }
                content { contentType(MediaType.APPLICATION_PROBLEM_JSON) }
                jsonPath("$.code") { value("UNSUPPORTED_CURRENCY_PAIR") }
                jsonPath("$.correlationId") { exists() }
            }
    }

    @Test
    fun `validacao de campos devolve lista de erros`() {
        mockMvc
            .post("/api/v1/exchange-rates") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"baseCurrency":"USD","quoteCurrency":"BRL","rate":"-1"}"""
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("VALIDATION_ERROR") }
                jsonPath("$.errors[0].field") { value("rate") }
            }
    }

    @Test
    fun `cotacao e imutavel no banco`() {
        assertThrows<DataIntegrityViolationException> { jdbc.update("UPDATE exchange_rate SET rate = 1") }
        assertThrows<DataIntegrityViolationException> { jdbc.update("DELETE FROM exchange_rate") }
    }

    @Test
    fun `simulacao em BRL devolve valores como string com 2 casas`() {
        val due = LocalDate.now().plusMonths(3)
        mockMvc
            .post("/api/v1/pricing/simulations") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"type":"DUPLICATA_MERCANTIL","faceValue":"100000.00","dueDate":"$due","paymentCurrency":"BRL"}"""
            }.andExpect {
                status { isOk() }
                jsonPath("$.monthlyRate") { value("0.025000") }
                jsonPath("$.presentValue") { isString() }
                jsonPath("$.fxRate") { doesNotExist() }
            }
    }

    @Test
    fun `JSON malformado responde 400 MALFORMED_REQUEST`() {
        mockMvc
            .post("/api/v1/pricing/simulations") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"type":"NAO_EXISTE"}"""
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("MALFORMED_REQUEST") }
            }
    }
}
