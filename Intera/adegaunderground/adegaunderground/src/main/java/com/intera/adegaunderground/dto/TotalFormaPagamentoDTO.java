package com.intera.adegaunderground.dto;

import java.math.BigDecimal;

/**
 * Total recebido em um caixa por forma de pagamento. {@code valorAplicado} é o líquido (sem troco),
 * a mesma base de vw_caixa_resumo. {@code dinheiro} indica o que entra no esperado da gaveta;
 * {@code geraSaldoDevedor} marca o fiado (vendido, mas não recebido).
 */
public record TotalFormaPagamentoDTO(
        String forma,
        String descricao,
        Boolean dinheiro,
        Boolean geraSaldoDevedor,
        Long quantidade,
        BigDecimal valorAplicado,
        BigDecimal troco
) {
}
