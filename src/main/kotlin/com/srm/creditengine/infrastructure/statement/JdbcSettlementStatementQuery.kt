package com.srm.creditengine.infrastructure.statement

import com.srm.creditengine.application.settlement.SettlementStatementQuery
import com.srm.creditengine.application.settlement.StatementFilter
import com.srm.creditengine.application.settlement.StatementLine
import com.srm.creditengine.application.settlement.StatementPage
import com.srm.creditengine.application.settlement.StatementTotal
import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.receivable.ReceivableType
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.util.UUID

/**
 * Extrato de liquidações em SQL nativo. O WHERE é montado só com os filtros presentes (sempre
 * parametrizado, nunca concatenando valores), o que mantém os planos usando os índices
 * ix_settlement_* em vez de predicados "(:x IS NULL OR col = :x)".
 * A tabela settlement já tem o snapshot do cedente, então não há JOIN.
 */
@Repository
class JdbcSettlementStatementQuery(
    private val jdbc: NamedParameterJdbcTemplate,
) : SettlementStatementQuery {
    @Transactional(readOnly = true)
    override fun find(
        filter: StatementFilter,
        page: Int,
        size: Int,
    ): StatementPage {
        val params =
            MapSqlParameterSource()
                .addValue("from", Timestamp.from(filter.from))
                .addValue("to", Timestamp.from(filter.to))
        val where = StringBuilder("WHERE s.settled_at >= :from AND s.settled_at < :to")
        filter.assignorDocument?.let {
            where.append(" AND s.assignor_document = :assignor")
            params.addValue("assignor", it)
        }
        filter.paymentCurrency?.let {
            where.append(" AND s.payment_currency = :currency")
            params.addValue("currency", it.name)
        }

        val lines =
            jdbc.query(
                """
                SELECT s.id, s.receivable_id, s.receivable_type, s.assignor_name, s.assignor_document, s.due_date,
                       s.term_months, s.face_value, s.present_value_brl, s.discount_brl, s.payment_currency,
                       s.payment_amount, s.fx_rate, s.settled_at
                  FROM settlement s
                  $where
                 ORDER BY s.settled_at DESC, s.id
                 LIMIT :limit OFFSET :offset
                """.trimIndent(),
                MapSqlParameterSource(params.values).addValue("limit", size).addValue("offset", page.toLong() * size),
            ) { rs, _ ->
                StatementLine(
                    settlementId = rs.getObject("id", UUID::class.java),
                    receivableId = rs.getObject("receivable_id", UUID::class.java),
                    receivableType = ReceivableType.valueOf(rs.getString("receivable_type")),
                    assignorName = rs.getString("assignor_name"),
                    assignorDocument = rs.getString("assignor_document"),
                    dueDate = rs.getDate("due_date").toLocalDate(),
                    termMonths = rs.getInt("term_months"),
                    faceValue = rs.getBigDecimal("face_value"),
                    presentValueBrl = rs.getBigDecimal("present_value_brl"),
                    discountBrl = rs.getBigDecimal("discount_brl"),
                    paymentCurrency = Currency.valueOf(rs.getString("payment_currency")),
                    paymentAmount = rs.getBigDecimal("payment_amount"),
                    fxRate = rs.getBigDecimal("fx_rate"),
                    settledAt = rs.getTimestamp("settled_at").toInstant(),
                )
            }

        val totals =
            jdbc.query(
                """
                SELECT s.payment_currency, count(*) AS cnt, sum(s.face_value) AS face, sum(s.present_value_brl) AS pv,
                       sum(s.discount_brl) AS discount, sum(s.payment_amount) AS paid
                  FROM settlement s
                  $where
                 GROUP BY s.payment_currency
                 ORDER BY s.payment_currency
                """.trimIndent(),
                params,
            ) { rs, _ ->
                StatementTotal(
                    paymentCurrency = Currency.valueOf(rs.getString("payment_currency")),
                    count = rs.getLong("cnt"),
                    faceValue = rs.getBigDecimal("face"),
                    presentValueBrl = rs.getBigDecimal("pv"),
                    discountBrl = rs.getBigDecimal("discount"),
                    paymentAmount = rs.getBigDecimal("paid"),
                )
            }

        return StatementPage(lines = lines, totalElements = totals.sumOf { it.count }, totals = totals)
    }
}
