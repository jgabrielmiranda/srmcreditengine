package com.srm.creditengine.domain.receivable

enum class ReceivableStatus {
    /** Cadastrado, aguardando liquidação (pagamento ao cedente). */
    PENDING,

    /** Liquidado: estado final, imutável. */
    SETTLED,
}
