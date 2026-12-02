package com.srm.creditengine.domain.pricing

import com.srm.creditengine.domain.receivable.ReceivableType
import org.springframework.stereotype.Component
import java.math.BigDecimal

/**
 * Cada tipo de recebível é uma Strategy registrada como bean. Adicionar um tipo =
 * novo valor no enum + nova classe aqui; o [PricingStrategyResolver] falha no startup
 * se algum tipo ficar sem regra.
 */
@Component
class DuplicataMercantilStrategy : PricingStrategy {
    override val type = ReceivableType.DUPLICATA_MERCANTIL
    override val monthlySpread = BigDecimal("0.015")
}

@Component
class ChequePreDatadoStrategy : PricingStrategy {
    override val type = ReceivableType.CHEQUE_PRE_DATADO
    override val monthlySpread = BigDecimal("0.025")
}
