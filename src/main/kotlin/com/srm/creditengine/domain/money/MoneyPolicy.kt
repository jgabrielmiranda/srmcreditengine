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

    /** Escala de publicação/armazenamento de taxas (fração decimal: 0.025000 = 2,5% a.m.). */
    const val RATE_SCALE: Int = 6

    fun round(value: BigDecimal): BigDecimal = value.setScale(SCALE, ROUNDING)

    /** Normaliza uma taxa para a escala canônica. Falha (em vez de arredondar) se a taxa tiver mais casas. */
    fun rate(value: BigDecimal): BigDecimal = value.setScale(RATE_SCALE, RoundingMode.UNNECESSARY)

    /** Verdadeiro se o valor já é um montante monetário válido (no máximo 2 casas). */
    fun hasMonetaryScale(value: BigDecimal): Boolean = value.stripTrailingZeros().scale() <= SCALE
}
