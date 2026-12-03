package com.srm.creditengine.domain.pricing

import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.exchange.CurrencyConverter
import com.srm.creditengine.domain.receivable.ReceivableType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.math.BigDecimal

/**
 * Aferição obrigatória do enunciado (seção 4.3), ao centavo.
 * Premissas fixas: taxa base 1,00% a.m., prazo em meses inteiros, HALF_EVEN só no resultado final,
 * cross-currency convertendo o VP em BRL já arredondado.
 * assertEquals em BigDecimal compara também a escala: "92859.94" != "92859.940".
 */
class GoldenCasesTest {
    private val engine =
        PricingEngine(
            PricingStrategyResolver(listOf(DuplicataMercantilStrategy(), ChequePreDatadoStrategy())),
            BigDecimal("0.01"),
        )

    @ParameterizedTest(name = "{0}: {1} de {2} em {3} meses pago em {4} -> {6}")
    @CsvSource(
        "C1, DUPLICATA_MERCANTIL, 100000.00, 3, BRL,       , 92859.94, 7140.06",
        "C2, CHEQUE_PRE_DATADO,   25000.00,  2, BRL,       , 23337.77, 1662.23",
        "C3, DUPLICATA_MERCANTIL, 100000.00, 3, USD, 5.4321, 17094.67, 7140.06",
    )
    fun `reproduz os golden cases ao centavo`(
        case: String,
        type: ReceivableType,
        faceValue: BigDecimal,
        termMonths: Int,
        paymentCurrency: Currency,
        brlPerUsd: BigDecimal?,
        expectedPaidAmount: BigDecimal,
        expectedDiscountBrl: BigDecimal,
    ) {
        val quote = engine.price(type, faceValue, termMonths)
        val paid = CurrencyConverter.fromBrl(quote.presentValue, paymentCurrency, brlPerUsd)

        assertEquals(expectedPaidAmount, paid, "$case: valor presente na moeda de pagamento")
        assertEquals(expectedDiscountBrl, quote.discount, "$case: deságio em BRL")
    }
}
