package com.srm.creditengine.application.shared

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Data de negócio da mesa (fuso de São Paulo), separada do relógio técnico (UTC). */
@Component
class BusinessCalendar(
    private val clock: Clock,
    @Value("\${app.business-zone:America/Sao_Paulo}") private val zone: ZoneId,
) {
    fun now(): Instant = clock.instant()

    fun today(): LocalDate = LocalDate.ofInstant(clock.instant(), zone)
}
