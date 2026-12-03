package com.srm.creditengine.domain.exchange

import com.srm.creditengine.domain.shared.InvalidPricingInputException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal

class CurrencyConverterTest {
    @Test
    fun `BRL para BRL nao exige cotacao`() {
        assertEquals(BigDecimal("10.00"), CurrencyConverter.fromBrl(BigDecimal("10.00"), Currency.BRL, null))
    }

    @Test
    fun `BRL para USD divide pela cotacao BRL por USD e arredonda HALF_EVEN`() {
        assertEquals(BigDecimal("1.84"), CurrencyConverter.fromBrl(BigDecimal("10.00"), Currency.USD, BigDecimal("5.4321")))
    }

    @Test
    fun `pagamento em USD sem cotacao valida falha`() {
        assertThrows<InvalidPricingInputException> { CurrencyConverter.fromBrl(BigDecimal.TEN, Currency.USD, null) }
        assertThrows<InvalidPricingInputException> { CurrencyConverter.fromBrl(BigDecimal.TEN, Currency.USD, BigDecimal.ZERO) }
    }
}
