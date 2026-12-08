package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * GET /clientes/{id}/fiado (D-U). {@code saldoAtual} = tbl_cliente.saldo_devedor. {@code saldoInicioPeriodo} =
 * saldo antes da primeira linha do período (com período aberto, o saldo antes de todo o histórico listado).
 * Linhas do mais recente ao mais antigo; {@code saldoApos} é o saldo corrido depois da linha.
 */
public record ExtratoFiadoDTO(
        Integer idCliente,
        String cliente,
        BigDecimal saldoAtual,
        LocalDate dataInicio,
        LocalDate dataFim,
        BigDecimal saldoInicioPeriodo,
        List<Linha> linhas
) {
    /**
     * {@code tipo}: VENDA (parte fiado da venda), RECEBIMENTO (pagamento do fiado) ou DEVOLUCAO (devolução
     * reembolsada em fiado). {@code valor} sempre positivo; {@code efeito} é o que a linha soma ao saldo hoje
     * (+ venda, − recebimento e devolução; 0 quando CANCELADA, porque o cancelamento desfez o efeito).
     * {@code idEvento}: a venda ou o recebimento (na DEVOLUCAO, a venda devolvida).
     */
    public record Linha(
            String tipo,
            Integer idEvento,
            Integer idDevolucao,
            LocalDateTime dataHora,
            String status,
            BigDecimal valor,
            BigDecimal efeito,
            BigDecimal saldoApos,
            String formaPagamento,
            Integer idCaixa,
            ResponsavelDTO funcionario,
            String descricao,
            LocalDateTime canceladoEm,
            String motivoCancelamento
    ) {
    }
}
