package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Recebimento de fiado (evento RECEBIMENTO). Resposta de POST /fiados/pagamento e de
 * POST /fiados/recebimentos/{id}/cancelamento. {@code idRecebimento} é o id do evento. {@code saldoAnterior} e
 * {@code saldoDevedor} são o saldo do cliente antes e depois da operação (pagamento ou estorno).
 * {@code status} CONCLUIDA ou CANCELADA; os campos de cancelamento são nulos enquanto CONCLUIDA.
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
        BigDecimal saldoDevedor,
        String status,
        LocalDateTime canceladoEm,
        Integer idFuncionarioCancelamento,
        String funcionarioCancelamento,
        String motivoCancelamento
) {
    /** Recebimento recém-criado (CONCLUIDA, sem dados de cancelamento). */
    public RecebimentoFiadoDTO(Integer idRecebimento, Integer idCliente, String cliente, BigDecimal valor,
                               String formaPagamento, String formaPagamentoDescricao, Integer idCaixa,
                               Integer idFuncionario, String funcionario, String observacao, LocalDateTime dataHora,
                               BigDecimal saldoAnterior, BigDecimal saldoDevedor) {
        this(idRecebimento, idCliente, cliente, valor, formaPagamento, formaPagamentoDescricao, idCaixa,
                idFuncionario, funcionario, observacao, dataHora, saldoAnterior, saldoDevedor, "CONCLUIDA",
                null, null, null, null);
    }
}
