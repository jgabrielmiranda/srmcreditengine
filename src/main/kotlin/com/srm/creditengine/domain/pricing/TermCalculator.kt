package com.srm.creditengine.domain.pricing

import com.srm.creditengine.domain.shared.InvalidPricingInputException
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Prazo em meses inteiros entre a data da operação e o vencimento.
 *
 * Premissa (SPEC.md): meses civis completos, **arredondando para cima** qualquer fração de mês.
 * Ex.: 02/12 -> 02/03 = 3 meses; 02/12 -> 03/03 = 4 meses.
 * Arredondar para cima é conservador para o fundo: dias extras de exposição nunca ficam sem desconto.
 */
object TermCalculator {
    fun monthsBetween(
        operationDate: LocalDate,
        dueDate: LocalDate,
    ): Int {
        if (!dueDate.isAfter(operationDate)) {
            throw InvalidPricingInputException("Vencimento ($dueDate) deve ser posterior à data da operação ($operationDate)")
        }
        val fullMonths = ChronoUnit.MONTHS.between(operationDate, dueDate)
        val hasRemainder = operationDate.plusMonths(fullMonths).isBefore(dueDate)
        return Math.toIntExact(if (hasRemainder) fullMonths + 1 else fullMonths)
    }
}
