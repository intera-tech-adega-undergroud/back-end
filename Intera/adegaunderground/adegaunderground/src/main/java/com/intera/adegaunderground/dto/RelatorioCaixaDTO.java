package com.intera.adegaunderground.dto;

import java.util.List;

/**
 * Relatório de um caixa (GET /caixas/{id}). {@code caixa} traz esperado, contado, diferença, o resumo da
 * vw_caixa_resumo e o total por forma de pagamento; {@code movimentos} lista sangrias, entradas adicionais e
 * devoluções em dinheiro em ordem cronológica. Num caixa ainda aberto, contado e diferença vêm nulos e o
 * resumo é o parcial do momento.
 */
public record RelatorioCaixaDTO(
        CaixaDTO caixa,
        String observacao,
        Integer idFechadoPor,
        String fechadoPor,
        List<MovimentoCaixaDTO> movimentos
) {
}
