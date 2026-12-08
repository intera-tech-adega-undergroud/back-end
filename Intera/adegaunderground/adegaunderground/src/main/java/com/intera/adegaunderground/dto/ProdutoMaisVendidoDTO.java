package com.intera.adegaunderground.dto;

import java.math.BigDecimal;

/**
 * Linha do ranking de mais vendidos, LÍQUIDA de devoluções parciais. {@code quantidade} é a soma de
 * item_evento.quantidade menos a quantidade devolvida do produto (combo = unidades do combo; dose/drink = doses).
 * {@code valor} é a soma dos subtotais gravados nos itens (antes do desconto da venda) menos o valor devolvido
 * (devolucao_item.valor). Devoluções pela data e caixa da devolução, como no resumo.
 */
public record ProdutoMaisVendidoDTO(
        Integer idProduto,
        String nome,
        String categoria,
        long quantidade,
        BigDecimal valor
) {
}
