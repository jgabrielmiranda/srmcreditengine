package com.srm.creditengine.api.settlement.dto

import com.srm.creditengine.domain.exchange.Currency
import jakarta.validation.constraints.NotNull

/** Entrada de `POST /api/v1/receivables/{id}/settlements`. */
data class SettleRequest(
    @field:NotNull val paymentCurrency: Currency?,
)
