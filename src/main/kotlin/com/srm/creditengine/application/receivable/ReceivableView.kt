package com.srm.creditengine.application.receivable

import com.srm.creditengine.domain.receivable.ReceivableStatus
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.infrastructure.persistence.ReceivableEntity
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class ReceivableView(
    val id: UUID,
    val type: ReceivableType,
    val documentNumber: String,
    val assignorName: String,
    val assignorDocument: String,
    val debtorName: String,
    val debtorDocument: String,
    val faceValue: BigDecimal,
    val dueDate: LocalDate,
    val status: ReceivableStatus,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    companion object {
        fun of(e: ReceivableEntity) =
            ReceivableView(
                id = e.getId(),
                type = e.type,
                documentNumber = e.documentNumber,
                assignorName = e.assignorName,
                assignorDocument = e.assignorDocument,
                debtorName = e.debtorName,
                debtorDocument = e.debtorDocument,
                faceValue = e.faceValue,
                dueDate = e.dueDate,
                status = e.status,
                createdAt = e.createdAt,
                updatedAt = e.updatedAt,
            )
    }
}
