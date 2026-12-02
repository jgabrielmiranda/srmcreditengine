package com.srm.creditengine.infrastructure.persistence

import com.srm.creditengine.domain.receivable.ReceivableStatus
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.domain.shared.ReceivableAlreadySettledException
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Entity
@Table(name = "receivable")
class ReceivableEntity(
    @Id private val id: UUID,
    @Enumerated(EnumType.STRING) val type: ReceivableType,
    @Column(name = "document_number") val documentNumber: String,
    @Column(name = "assignor_name") val assignorName: String,
    @Column(name = "assignor_document") val assignorDocument: String,
    @Column(name = "debtor_name") val debtorName: String,
    @Column(name = "debtor_document") val debtorDocument: String,
    @Column(name = "face_value", precision = 19, scale = 2) val faceValue: BigDecimal,
    @Column(name = "due_date") val dueDate: LocalDate,
    @Column(name = "created_at") val createdAt: Instant,
) : AssignedIdEntity() {
    override fun getId(): UUID = id

    @Enumerated(EnumType.STRING)
    var status: ReceivableStatus = ReceivableStatus.PENDING
        protected set

    @Column(name = "updated_at")
    var updatedAt: Instant = createdAt
        protected set

    /** Optimistic locking: duas liquidações concorrentes do mesmo título não passam juntas. */
    @Version
    var version: Long = 0
        protected set

    fun markSettled(at: Instant) {
        if (status == ReceivableStatus.SETTLED) throw ReceivableAlreadySettledException(id)
        status = ReceivableStatus.SETTLED
        updatedAt = at
    }
}

interface ReceivableRepository :
    JpaRepository<ReceivableEntity, UUID>,
    JpaSpecificationExecutor<ReceivableEntity> {
    fun existsByTypeAndDocumentNumberAndAssignorDocument(
        type: ReceivableType,
        documentNumber: String,
        assignorDocument: String,
    ): Boolean
}
