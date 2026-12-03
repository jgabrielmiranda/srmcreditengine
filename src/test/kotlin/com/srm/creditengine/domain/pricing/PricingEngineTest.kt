package com.srm.creditengine.domain.pricing

import com.srm.creditengine.domain.money.MoneyPolicy
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.domain.shared.InvalidPricingInputException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.math.BigDecimal

class PricingEngineTest {
    private val resolver = PricingStrategyResolver(listOf(DuplicataMercantilStrategy(), ChequePreDatadoStrategy()))
    private val engine = PricingEngine(resolver, BigDecimal("0.01"))

    @Test
    fun `taxa mensal = taxa base + spread do tipo`() {
        assertEquals(BigDecimal("0.025000"), engine.price(ReceivableType.DUPLICATA_MERCANTIL, BigDecimal("100"), 1).monthlyRate)
        assertEquals(BigDecimal("0.035000"), engine.price(ReceivableType.CHEQUE_PRE_DATADO, BigDecimal("100"), 1).monthlyRate)
    }

    @Test
    fun `prazo zero nao desconta`() {
        val quote = engine.price(ReceivableType.CHEQUE_PRE_DATADO, BigDecimal("1234.56"), 0)
        assertEquals(BigDecimal("1234.56"), quote.presentValue)
        assertEquals(BigDecimal("0.00"), quote.discount)
    }

    @Test
    fun `resultado sempre com escala 2 e deságio exato`() {
        val quote = engine.price(ReceivableType.DUPLICATA_MERCANTIL, BigDecimal("0.01"), 12)
        assertEquals(2, quote.presentValue.scale())
        assertEquals(quote.faceValue, quote.presentValue + quote.discount)
    }

    @Test
    fun `valores grandes nao perdem precisao`() {
        // 999.999.999.999,99 / 1,025^360: confere contra o cálculo independente em DECIMAL128.
        val face = BigDecimal("999999999999.99")
        val expected = MoneyPolicy.round(face.divide(BigDecimal("1.025").pow(360, MoneyPolicy.CALCULATION), MoneyPolicy.CALCULATION))
        assertEquals(expected, engine.price(ReceivableType.DUPLICATA_MERCANTIL, face, 360).presentValue)
    }

    @Test
    fun `arredonda apenas no final - nao acumula arredondamentos intermediarios`() {
        // Arredondar o fator 1,025^3 = 1,076890625 para 1,08 antes da divisão daria 92592.59 (errado).
        val quote = engine.price(ReceivableType.DUPLICATA_MERCANTIL, BigDecimal("100000.00"), 3)
        assertEquals(BigDecimal("92859.94"), quote.presentValue)
    }

    @ParameterizedTest
    @CsvSource("0.125, 0.12", "0.135, 0.14", "0.145, 0.14", "-0.125, -0.12", "2.5050, 2.50", "2.5051, 2.51")
    fun `politica de arredondamento e HALF_EVEN`(
        raw: BigDecimal,
        expected: BigDecimal,
    ) {
        assertEquals(expected, MoneyPolicy.round(raw))
    }

    @ParameterizedTest
    @CsvSource("0", "-10.00", "10.001")
    fun `rejeita valor de face invalido`(face: BigDecimal) {
        assertThrows<InvalidPricingInputException> { engine.price(ReceivableType.DUPLICATA_MERCANTIL, face, 3) }
    }

    @Test
    fun `aceita valor de face com zeros a direita alem de 2 casas`() {
        assertEquals(BigDecimal("100.00"), engine.price(ReceivableType.DUPLICATA_MERCANTIL, BigDecimal("100.0000"), 0).faceValue)
    }

    @ParameterizedTest
    @CsvSource("-1", "361")
    fun `rejeita prazo fora do intervalo`(term: Int) {
        assertThrows<InvalidPricingInputException> { engine.price(ReceivableType.DUPLICATA_MERCANTIL, BigDecimal("10"), term) }
    }

    @Test
    fun `resolver falha no startup se faltar strategy para algum tipo`() {
        assertThrows<IllegalStateException> { PricingStrategyResolver(listOf(DuplicataMercantilStrategy())) }
    }

    @Test
    fun `resolver falha no startup com strategies duplicadas`() {
        assertThrows<IllegalStateException> {
            PricingStrategyResolver(listOf(DuplicataMercantilStrategy(), DuplicataMercantilStrategy(), ChequePreDatadoStrategy()))
        }
    }
}
