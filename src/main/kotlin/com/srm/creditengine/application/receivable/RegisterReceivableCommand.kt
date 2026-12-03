package com.srm.creditengine.application.receivable

import com.srm.creditengine.domain.money.MoneyPolicy
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.domain.shared.InvalidPricingInputException
import java.math.BigDecimal
import java.time.LocalDate

/** Comando normalizado: é também a base do hash de idempotência (mesmo título => mesmo hash). */
data class RegisterReceivableCommand(
    val type: ReceivableType,
    val documentNumber: String,
    val assignorName: String,
    val assignorDocument: String,
    val debtorName: String,
    val debtorDocument: String,
    val faceValue: BigDecimal,
    val dueDate: LocalDate,
) {
    companion object {
        fun normalized(
            type: ReceivableType,
            documentNumber: String,
            assignorName: String,
            assignorDocument: String,
            debtorName: String,
            debtorDocument: String,
            faceValue: BigDecimal,
            dueDate: LocalDate,
        ): RegisterReceivableCommand {
            if (!MoneyPolicy.hasMonetaryScale(faceValue)) {
                throw InvalidPricingInputException("Valor de face deve ter no máximo 2 casas decimais")
            }
            return RegisterReceivableCommand(
                type = type,
                documentNumber = documentNumber.trim().uppercase(),
                assignorName = assignorName.trim(),
                assignorDocument = assignorDocument.filter(Char::isDigit),
                debtorName = debtorName.trim(),
                debtorDocument = debtorDocument.filter(Char::isDigit),
                faceValue = MoneyPolicy.round(faceValue),
                dueDate = dueDate,
            )
        }
    }
}
