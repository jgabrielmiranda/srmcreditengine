package com.srm.creditengine.application.pricing

data class SimulationResult(
    val priced: PricedReceivable,
    /** Verdadeiro quando a cotação usada já passou da idade máxima: a liquidação tentará atualizá-la. */
    val exchangeRateStale: Boolean,
)
