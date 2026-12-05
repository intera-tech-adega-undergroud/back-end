package com.intera.adegaunderground.dto;

import java.math.BigDecimal;

/**
 * Linha do ranking por vendedor. {@code faturamentoBruto} = soma do total gravado nas vendas CONCLUIDAS do período;
 * {@code devolucoes} = devoluções parciais feitas no período sobre vendas desse funcionário (pela data da devolução);
 * {@code faturamentoLiquido} = bruto − devoluções. {@code ativo} = false marca funcionário desativado.
 */
public record VendedorRankingDTO(
        Integer idFuncionario,
        String nome,
        boolean ativo,
        long quantidadeVendas,
        BigDecimal faturamentoBruto,
        BigDecimal devolucoes,
        BigDecimal faturamentoLiquido
) {
}
