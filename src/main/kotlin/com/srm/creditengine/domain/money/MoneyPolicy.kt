package com.srm.creditengine.domain.money

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Política numérica única do sistema (ver SPEC.md, "Precisão numérica").
 *
 * - Cálculos intermediários: BigDecimal com MathContext.DECIMAL128 (34 dígitos significativos).
 * - Arredondamento: HALF_EVEN (banker's rounding) para 2 casas, aplicado **apenas** no resultado final
 *   de cada valor monetário publicado (valor presente, valor convertido). Nunca em etapas intermediárias.
 */
object MoneyPolicy {
    const val SCALE: Int = 2
    val ROUNDING: RoundingMode = RoundingMode.HALF_EVEN
    val CALCULATION: MathContext = MathContext.DECIMAL128

    fun round(value: BigDecimal): BigDecimal = value.setScale(SCALE, ROUNDING)

    /** Verdadeiro se o valor já é um montante monetário válido (no máximo 2 casas). */
    fun hasMonetaryScale(value: BigDecimal): Boolean = value.stripTrailingZeros().scale() <= SCALE
}
