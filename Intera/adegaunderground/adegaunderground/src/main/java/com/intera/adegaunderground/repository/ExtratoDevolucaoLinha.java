package com.intera.adegaunderground.repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Devolução parcial reembolsada em fiado (abateu o saldo devedor) de uma venda do cliente. */
public record ExtratoDevolucaoLinha(
        Integer idDevolucao,
        Integer idEvento,
        LocalDateTime dataHora,
        BigDecimal valor,
        Integer idCaixa,
        Integer idFuncionario,
        String funcionario,
        String motivo
) {
}
