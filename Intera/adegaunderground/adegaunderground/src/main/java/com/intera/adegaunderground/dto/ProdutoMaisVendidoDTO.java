package com.intera.adegaunderground.dto;

import java.math.BigDecimal;

/**
 * Linha do ranking de mais vendidos. {@code quantidade} é a soma de item_evento.quantidade (combo = unidades do
 * combo; dose/drink = doses). {@code valor} é a soma dos subtotais gravados nos itens (antes do desconto da venda).
 */
public record ProdutoMaisVendidoDTO(
        Integer idProduto,
        String nome,
        String categoria,
        long quantidade,
        BigDecimal valor
) {
}
