package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.StatusVenda;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Linha do histórico de vendas lida do banco, só com as colunas gravadas na própria venda (tbl_evento).
 * {@code formaPagamentoLegado} é o texto antigo de tbl_evento, usado quando a venda não tem a divisão
 * do pagamento registrada.
 */
public record VendaHistoricoLinha(
        Integer id,
        LocalDateTime dataHora,
        StatusVenda status,
        Integer idResponsavel,
        String responsavel,
        Integer idCaixa,
        BigDecimal total,
        BigDecimal descontoValor,
        String formaPagamentoLegado,
        Boolean valoresEstimados
) {
}
