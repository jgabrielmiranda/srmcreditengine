package com.srm.creditengine.domain.receivable

enum class ReceivableType(
    val description: String,
) {
    DUPLICATA_MERCANTIL("Duplicata Mercantil"),
    CHEQUE_PRE_DATADO("Cheque Pré-datado"),
}
