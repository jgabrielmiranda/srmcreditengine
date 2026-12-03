package com.srm.creditengine.application.settlement

import com.srm.creditengine.domain.exchange.Currency
import java.util.UUID

data class SettleCommand(
    val receivableId: UUID,
    val paymentCurrency: Currency,
)
