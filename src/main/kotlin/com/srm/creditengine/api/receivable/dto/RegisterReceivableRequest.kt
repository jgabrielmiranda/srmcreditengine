package com.srm.creditengine.api.receivable.dto

import com.srm.creditengine.application.receivable.RegisterReceivableCommand
import com.srm.creditengine.domain.receivable.ReceivableType
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.LocalDate

/** CPF ou CNPJ, com ou sem máscara (a normalização para só dígitos acontece no comando). */
private const val CPF_OR_CNPJ = "^(\\d{11}|\\d{14}|\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}|\\d{2}\\.\\d{3}\\.\\d{3}/\\d{4}-\\d{2})$"

/** Entrada de `POST /api/v1/receivables`. Convertida em [RegisterReceivableCommand] já normalizado. */
data class RegisterReceivableRequest(
    @field:NotNull val type: ReceivableType?,
    @field:NotBlank @field:Size(max = 60) val documentNumber: String?,
    @field:NotBlank @field:Size(max = 200) val assignorName: String?,
    @field:NotBlank @field:Pattern(regexp = CPF_OR_CNPJ, message = "deve ser CPF ou CNPJ") val assignorDocument: String?,
    @field:NotBlank @field:Size(max = 200) val debtorName: String?,
    @field:NotBlank @field:Pattern(regexp = CPF_OR_CNPJ, message = "deve ser CPF ou CNPJ") val debtorDocument: String?,
    @field:NotNull
    @field:DecimalMin("0.01")
    @field:Digits(integer = 15, fraction = 2)
    val faceValue: BigDecimal?,
    @field:NotNull val dueDate: LocalDate?,
) {
    fun toCommand() =
        RegisterReceivableCommand.normalized(
            type!!,
            documentNumber!!,
            assignorName!!,
            assignorDocument!!,
            debtorName!!,
            debtorDocument!!,
            faceValue!!,
            dueDate!!,
        )
}
