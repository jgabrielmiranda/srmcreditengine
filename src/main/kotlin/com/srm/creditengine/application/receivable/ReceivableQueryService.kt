package com.srm.creditengine.application.receivable

import com.srm.creditengine.application.audit.AuditEventView
import com.srm.creditengine.application.audit.AuditTrail
import com.srm.creditengine.domain.receivable.ReceivableStatus
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.domain.shared.ResourceNotFoundException
import com.srm.creditengine.infrastructure.persistence.ReceivableEntity
import com.srm.creditengine.infrastructure.persistence.ReceivableRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.util.UUID

data class ReceivableFilter(
    val type: ReceivableType? = null,
    val status: ReceivableStatus? = null,
    /** Trecho do nome ou documento (só dígitos) do cedente. */
    val assignor: String? = null,
    val dueFrom: LocalDate? = null,
    val dueTo: LocalDate? = null,
)

@Service
@Transactional(readOnly = true)
class ReceivableQueryService(
    private val repository: ReceivableRepository,
    private val auditTrail: AuditTrail,
) {
    fun search(
        filter: ReceivableFilter,
        page: Int,
        size: Int,
    ): Page<ReceivableView> {
        val pageable = PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")))
        return repository.findAll(specification(filter), pageable).map(ReceivableView::of)
    }

    fun get(id: UUID): ReceivableView = ReceivableView.of(load(id))

    fun auditTrail(id: UUID): List<AuditEventView> {
        load(id)
        return auditTrail.findByReceivable(id)
    }

    private fun load(id: UUID): ReceivableEntity = repository.findById(id).orElseThrow { ResourceNotFoundException("Recebível", id) }

    private fun specification(f: ReceivableFilter): Specification<ReceivableEntity> =
        Specification { root, _, cb ->
            val predicates =
                buildList {
                    f.type?.let { add(cb.equal(root.get<ReceivableType>("type"), it)) }
                    f.status?.let { add(cb.equal(root.get<ReceivableStatus>("status"), it)) }
                    f.dueFrom?.let { add(cb.greaterThanOrEqualTo(root.get("dueDate"), it)) }
                    f.dueTo?.let { add(cb.lessThanOrEqualTo(root.get("dueDate"), it)) }
                    f.assignor?.trim()?.takeIf { it.isNotEmpty() }?.let { term ->
                        val digits = term.filter(Char::isDigit)
                        val byName = cb.like(cb.lower(root.get("assignorName")), "%${escapeLike(term.lowercase())}%", '\\')
                        add(if (digits.length >= 3) cb.or(byName, cb.like(root.get("assignorDocument"), "$digits%")) else byName)
                    }
                }
            cb.and(*predicates.toTypedArray())
        }

    private fun escapeLike(value: String) = value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
