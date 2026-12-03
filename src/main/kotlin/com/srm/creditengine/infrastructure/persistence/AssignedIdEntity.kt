package com.srm.creditengine.infrastructure.persistence

import jakarta.persistence.MappedSuperclass
import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import jakarta.persistence.Transient
import org.springframework.data.domain.Persistable
import java.util.UUID

/**
 * Entidades com UUID gerado pela aplicação. Sem isto, o Spring Data trataria todo save() como merge
 * (SELECT + INSERT). Com Persistable, um registro novo vira um INSERT direto.
 */
@MappedSuperclass
abstract class AssignedIdEntity : Persistable<UUID> {
    @Transient
    private var newEntity: Boolean = true

    override fun isNew(): Boolean = newEntity

    @PostLoad
    @PostPersist
    fun markNotNew() {
        newEntity = false
    }
}
