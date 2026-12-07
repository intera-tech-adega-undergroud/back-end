package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.TipoMovimentoEstoque;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Linha de GET /estoque/movimentos lida pela consulta (movimento + nome do produto e do responsável). */
public record MovimentoEstoqueLinha(
        Integer id,
        Integer idProduto,
        String nomeProduto,
        TipoMovimentoEstoque tipo,
        Integer delta,
        Integer saldoAnterior,
        Integer saldoPosterior,
        Integer idFuncionario,
        String nomeFuncionario,
        String motivo,
        Integer idEvento,
        LocalDateTime criadoEm,
        BigDecimal custoTotal
) {
}
