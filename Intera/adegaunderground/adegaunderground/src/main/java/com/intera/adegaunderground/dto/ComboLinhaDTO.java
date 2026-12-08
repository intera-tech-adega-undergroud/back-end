package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Combo;

/**
 * Linha de GET /combos (uma por componente de cada combo). Mantém os nomes de antes (produtoPai, produtoFilho,
 * quantidade); os produtos saem como StockProductDTO, com os mesmos nomes de campo da entidade. O dono pode ser
 * COMBO ou DRINK; {@code quantidadeMl} só vem preenchido na linha em ml de um DRINK.
 */
public record ComboLinhaDTO(
        StockProductDTO produtoPai,
        StockProductDTO produtoFilho,
        Integer quantidade,
        Integer quantidadeMl
) {
    public static ComboLinhaDTO de(Combo combo) {
        return new ComboLinhaDTO(StockProductDTO.from(combo.getProdutoPai()),
                StockProductDTO.from(combo.getProdutoFilho()), combo.getQuantidade(), combo.getQuantidadeMl());
    }
}
