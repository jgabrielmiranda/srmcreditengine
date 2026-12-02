package com.srm.creditengine.api.shared.dto

import org.springframework.data.domain.Page

/** Envelope de paginação estável (não expõe a estrutura interna do PageImpl do Spring). */
data class PageResponse<T>(
    val content: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
) {
    companion object {
        fun <S, T> of(
            page: Page<S>,
            mapper: (S) -> T,
        ) = PageResponse(page.content.map(mapper), page.number, page.size, page.totalElements, page.totalPages)
    }
}
