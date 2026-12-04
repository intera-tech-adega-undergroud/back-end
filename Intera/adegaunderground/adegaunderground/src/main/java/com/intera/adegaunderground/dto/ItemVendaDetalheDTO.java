package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.ItemEvento;

import java.math.BigDecimal;

public record ItemVendaDetalheDTO(
        Integer idProduto,
        String produto,
        Integer quantidade,
        BigDecimal precoUnitario,
        BigDecimal subtotal
) {
    public static ItemVendaDetalheDTO de(ItemEvento i) {
        return new ItemVendaDetalheDTO(
                i.getProduto().getIdProduto(),
                i.getProduto().getNome(),
                i.getQuantidade(),
                i.getPrecoUnitario(),
                i.getSubtotalItem()
        );
    }
}
