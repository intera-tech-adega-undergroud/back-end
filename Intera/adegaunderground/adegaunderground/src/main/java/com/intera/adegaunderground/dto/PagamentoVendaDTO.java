package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.EventoPagamento;

import java.math.BigDecimal;

/** Uma parcela do pagamento de uma venda já registrada (valor recebido, aplicado e troco). */
public record PagamentoVendaDTO(
        String forma,
        String descricao,
        BigDecimal valorRecebido,
        BigDecimal valorAplicado,
        BigDecimal troco
) {
    public static PagamentoVendaDTO de(EventoPagamento p) {
        return new PagamentoVendaDTO(
                p.getFormaPagamento().getCodigo(),
                p.getFormaPagamento().getDescricao(),
                p.getValorRecebido(),
                p.getValorAplicado(),
                p.getTroco()
        );
    }
}
