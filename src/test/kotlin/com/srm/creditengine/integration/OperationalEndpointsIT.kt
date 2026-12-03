package com.srm.creditengine.integration

import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.LocalDate

@AutoConfigureObservability
class OperationalEndpointsIT : IntegrationTest() {
    @Test
    fun `contrato OpenAPI documenta o header de idempotencia`() {
        mockMvc.get("/v3/api-docs").andExpect {
            status { isOk() }
            content { string(containsString("Idempotency-Key")) }
            content { string(containsString("/api/v1/receivables/{id}/settlements")) }
        }
    }

    @Test
    fun `metricas de negocio expostas no formato Prometheus`() {
        mockMvc.post("/api/v1/pricing/simulations") {
            contentType = MediaType.APPLICATION_JSON
            val due = LocalDate.now().plusMonths(1)
            content = """{"type":"CHEQUE_PRE_DATADO","faceValue":"10.00","dueDate":"$due","paymentCurrency":"BRL"}"""
        }

        mockMvc.get("/actuator/prometheus").andExpect {
            status { isOk() }
            content { string(containsString("credit_engine_pricing_seconds")) }
        }
    }

    @Test
    fun `respostas carregam X-Correlation-Id`() {
        mockMvc.get("/api/v1/receivable-types") { header("X-Correlation-Id", "test-correlation-1") }.andExpect {
            status { isOk() }
            header { string("X-Correlation-Id", "test-correlation-1") }
            jsonPath("$[0].monthlyRate") { value("0.025000") }
        }
    }
}
