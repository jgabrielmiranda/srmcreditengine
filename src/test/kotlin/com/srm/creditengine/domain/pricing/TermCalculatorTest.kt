package com.srm.creditengine.domain.pricing

import com.srm.creditengine.domain.shared.InvalidPricingInputException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDate

class TermCalculatorTest {
    @ParameterizedTest(name = "{0} -> {1} = {2} meses")
    @CsvSource(
        "2026-12-02, 2027-03-02, 3",
        "2026-12-02, 2027-03-03, 4",
        "2026-12-02, 2026-12-03, 1",
        "2026-01-31, 2026-02-28, 1",
        "2026-01-31, 2026-03-01, 2",
        "2026-12-02, 2027-12-02, 12",
    )
    fun `conta meses civis arredondando fracoes para cima`(
        operation: LocalDate,
        due: LocalDate,
        expected: Int,
    ) {
        assertEquals(expected, TermCalculator.monthsBetween(operation, due))
    }

    @Test
    fun `vencimento igual ou anterior a operacao e invalido`() {
        val today = LocalDate.of(2026, 12, 2)
        assertThrows<InvalidPricingInputException> { TermCalculator.monthsBetween(today, today) }
        assertThrows<InvalidPricingInputException> { TermCalculator.monthsBetween(today, today.minusDays(1)) }
    }
}
