package com.srm.creditengine.api.settlement.dto

import com.srm.creditengine.application.settlement.StatementLine
import com.srm.creditengine.application.settlement.StatementTotal

/** Saída de `GET /api/v1/settlements/statement`: página de lançamentos + totais por moeda do filtro inteiro. */
data class StatementResponse(
    val content: List<StatementLine>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
    val totals: List<StatementTotal>,
)
