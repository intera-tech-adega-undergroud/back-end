package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Um balde da série do dashboard (hora ou dia, conforme {@code granularidadeSerie} do resumo). {@code inicio} é o
 * começo do balde. Vendas e faturamento bruto pela data da venda; devoluções pela data da devolução.
 */
public record PontoSerieDashboardDTO(
        LocalDateTime inicio,
        long quantidadeVendas,
        BigDecimal faturamentoBruto,
        BigDecimal devolucoes,
        BigDecimal faturamentoLiquido
) {
}
