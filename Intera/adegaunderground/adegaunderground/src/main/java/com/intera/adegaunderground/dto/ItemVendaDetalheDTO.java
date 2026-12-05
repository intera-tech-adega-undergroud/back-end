package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.ItemEvento;

import java.math.BigDecimal;

/**
 * Item da venda. {@code precoUnitario} é o preço efetivamente cobrado (já com a promoção) e {@code subtotal} =
 * quantidade × precoUnitario. Campos da promoção (D-Q, acrescentados no fim): {@code precoCheio} (preço de tabela
 * na venda; em venda antiga = precoUnitario), {@code descontoPromocao} (desconto da linha, 0 sem promoção),
 * {@code idPromocao}/{@code promocao} (nome atual da promoção; null sem promoção).
 */
public record ItemVendaDetalheDTO(
        Integer idProduto,
        String produto,
        Integer quantidade,
        BigDecimal precoUnitario,
        BigDecimal subtotal,
        BigDecimal precoCheio,
        BigDecimal descontoPromocao,
        Integer idPromocao,
        String promocao
) {
    public ItemVendaDetalheDTO(Integer idProduto, String produto, Integer quantidade, BigDecimal precoUnitario,
                               BigDecimal subtotal) {
        this(idProduto, produto, quantidade, precoUnitario, subtotal, precoUnitario, BigDecimal.ZERO, null, null);
    }

    public static ItemVendaDetalheDTO de(ItemEvento i) {
        return new ItemVendaDetalheDTO(
                i.getProduto().getIdProduto(),
                i.getProduto().getNome(),
                i.getQuantidade(),
                i.getPrecoUnitario(),
                i.getSubtotalItem(),
                i.getPrecoCheio() != null ? i.getPrecoCheio() : i.getPrecoUnitario(),
                i.getDescontoPromocao() != null ? i.getDescontoPromocao() : BigDecimal.ZERO,
                i.getPromocao() == null ? null : i.getPromocao().getIdPromocao(),
                i.getPromocao() == null ? null : i.getPromocao().getNome()
        );
    }
}
