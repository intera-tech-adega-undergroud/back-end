package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Resposta de POST /fiados/pagamento: o recebimento gravado (evento RECEBIMENTO) e o saldo do cliente depois dele.
 * {@code idRecebimento} é o id do evento.
 */
public record RecebimentoFiadoDTO(
        Integer idRecebimento,
        Integer idCliente,
        String cliente,
        BigDecimal valor,
        String formaPagamento,
        String formaPagamentoDescricao,
        Integer idCaixa,
        Integer idFuncionario,
        String funcionario,
        String observacao,
        LocalDateTime dataHora,
        BigDecimal saldoAnterior,
        BigDecimal saldoDevedor
) {
}
