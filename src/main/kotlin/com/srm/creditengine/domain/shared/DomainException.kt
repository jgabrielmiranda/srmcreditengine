package com.srm.creditengine.domain.shared

/**
 * Raiz de todas as falhas de negócio. É selada para que o tradutor HTTP
 * (GlobalExceptionHandler) seja obrigado pelo compilador a mapear cada caso.
 * O domínio não conhece status HTTP: só expõe um código estável para o cliente.
 */
sealed class DomainException(
    val code: String,
    message: String,
) : RuntimeException(message)

class ResourceNotFoundException(resource: String, id: Any) :
    DomainException("RESOURCE_NOT_FOUND", "$resource '$id' não encontrado")

class InvalidPricingInputException(message: String) :
    DomainException("INVALID_PRICING_INPUT", message)

class UnsupportedCurrencyPairException(message: String) :
    DomainException("UNSUPPORTED_CURRENCY_PAIR", message)

class ExchangeRateUnavailableException(message: String) :
    DomainException("FX_RATE_UNAVAILABLE", message)

class DuplicateReceivableException(message: String) :
    DomainException("DUPLICATE_RECEIVABLE", message)

class ReceivableAlreadySettledException(receivableId: Any) :
    DomainException("ALREADY_SETTLED", "Recebível '$receivableId' já foi liquidado")

class IdempotencyKeyReusedException(key: String) :
    DomainException(
        "IDEMPOTENCY_KEY_REUSED",
        "Idempotency-Key '$key' já foi usada com um payload diferente",
    )

class RequestInProgressException(key: String) :
    DomainException(
        "REQUEST_IN_PROGRESS",
        "Uma requisição com a Idempotency-Key '$key' ainda está em processamento",
    )
