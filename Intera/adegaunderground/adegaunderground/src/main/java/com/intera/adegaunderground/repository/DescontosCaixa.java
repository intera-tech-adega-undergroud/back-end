package com.intera.adegaunderground.repository;

import java.math.BigDecimal;

/**
 * Descontos das vendas CONCLUIDAS de um caixa: soma de {@code tbl_evento.desconto_valor} e quantas vendas
 * tiveram desconto. Caixa sem venda com desconto não aparece na consulta (o serviço completa com zero).
 */
public record DescontosCaixa(Integer idCaixa, BigDecimal totalDescontos, Long quantidadeVendasComDesconto) {

    public static DescontosCaixa zero(Integer idCaixa) {
        return new DescontosCaixa(idCaixa, BigDecimal.ZERO, 0L);
    }
}
