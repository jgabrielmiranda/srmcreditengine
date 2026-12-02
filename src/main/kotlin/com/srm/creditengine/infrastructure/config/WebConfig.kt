package com.srm.creditengine.infrastructure.config

import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.SerializerProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.config.annotation.CorsRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import java.math.BigDecimal
import java.time.Clock

@Configuration
class WebConfig(
    @Value("\${app.cors.allowed-origins}") private val allowedOrigins: List<String>,
) : WebMvcConfigurer {
    override fun addCorsMappings(registry: CorsRegistry) {
        registry
            .addMapping("/api/**")
            .allowedOrigins(*allowedOrigins.toTypedArray())
            .allowedMethods("GET", "POST")
            .allowedHeaders("*")
            .exposedHeaders("X-Correlation-Id", "Idempotent-Replayed", "Location")
    }

    @Bean
    fun clock(): Clock = Clock.systemUTC()

    /**
     * Valores monetários e taxas saem no JSON como string ("92859.94"), nunca como número:
     * clientes JavaScript fariam parse para IEEE-754 e perderiam precisão.
     * Na entrada, o Jackson converte número ou string diretamente para BigDecimal, sem passar por double.
     */
    @Bean
    fun bigDecimalAsString(): Jackson2ObjectMapperBuilderCustomizer =
        Jackson2ObjectMapperBuilderCustomizer { builder ->
            builder.serializerByType(BigDecimal::class.java, PlainBigDecimalSerializer)
        }

    private object PlainBigDecimalSerializer : JsonSerializer<BigDecimal>() {
        override fun serialize(
            value: BigDecimal,
            gen: JsonGenerator,
            serializers: SerializerProvider,
        ) {
            gen.writeString(value.toPlainString())
        }
    }
}
