package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.StatusVenda;
import com.intera.adegaunderground.entity.TipoEvento;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Venda ou recebimento do cliente para o extrato de fiado. {@code valorFiado} = soma dos pagamentos em forma que
 * gera saldo devedor; {@code quantidadePagamentos} = 0 em venda antiga sem divisão de pagamento.
 */
public record ExtratoEventoLinha(
        Integer idEvento,
        TipoEvento tipo,
        StatusVenda status,
        LocalDateTime dataHora,
        BigDecimal total,
        Boolean pago,
        String formaPagamento,
        String descricao,
        Integer idCaixa,
        Integer idFuncionario,
        String funcionario,
        LocalDateTime canceladoEm,
        String motivoCancelamento,
        BigDecimal valorFiado,
        Long quantidadePagamentos
) {
}
