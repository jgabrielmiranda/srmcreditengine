package com.srm.creditengine.api.shared

import com.srm.creditengine.application.idempotency.IdempotentResult
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import java.net.URI

/** Header obrigatório nas operações de escrita idempotentes (cadastro e liquidação). */
const val IDEMPOTENCY_HEADER = "Idempotency-Key"

/** Sinaliza ao cliente que a resposta é a original, devolvida por replay da mesma chave. */
const val REPLAYED_HEADER = "Idempotent-Replayed"

/** Converte o resultado idempotente em `201 Created` com `Location` e o header de replay. */
fun <T> IdempotentResult<T>.toCreatedResponse(location: URI): ResponseEntity<T> =
    ResponseEntity
        .status(HttpStatus.CREATED)
        .location(location)
        .header(REPLAYED_HEADER, replayed.toString())
        .body(body)
