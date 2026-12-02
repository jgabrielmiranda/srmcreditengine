package com.srm.creditengine.infrastructure.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import org.springdoc.core.utils.SpringDocUtils
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.math.BigDecimal

@Configuration
class OpenApiConfig {
    init {
        // Documenta BigDecimal como string, coerente com a serialização real.
        SpringDocUtils.getConfig().replaceWithClass(BigDecimal::class.java, String::class.java)
    }

    @Bean
    fun openApi(): OpenAPI =
        OpenAPI().info(
            Info()
                .title("SRM Credit Engine API")
                .version("v1")
                .description(
                    """
                    Precificação, cadastro e liquidação de recebíveis multimoedas (BRL/USD).

                    * Valores monetários trafegam como **string** decimal com 2 casas (ex.: "92859.94").
                    * Endpoints de escrita de recebíveis e liquidações exigem o header **Idempotency-Key**
                      (8 a 100 caracteres). Repetir a mesma chave com o mesmo payload devolve a resposta original
                      (header `Idempotent-Replayed: true`); com payload diferente, devolve 422.
                    * Erros seguem RFC 7807 (`application/problem+json`) com `code` estável e `correlationId`.
                    """.trimIndent(),
                ),
        )
}
