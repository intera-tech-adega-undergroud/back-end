package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Preço promocional de um produto agora (GET /promocoes/vigentes), calculado pelo mesmo código da venda.
 * {@code precoPromocional} = precoCheio − descontoPorUnidade (≥ 0).
 */
public record PrecoPromocionalDTO(
        Integer idProduto,
        String produto,
        BigDecimal precoCheio,
        BigDecimal descontoPorUnidade,
        BigDecimal precoPromocional,
        Integer idPromocao,
        String promocao,
        String alvo,
        String tipoBeneficio,
        BigDecimal valor,
        LocalDateTime fimVigencia
) {
}
