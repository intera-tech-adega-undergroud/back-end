package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.MovimentoEstoque;
import com.intera.adegaunderground.repository.MovimentoEstoqueLinha;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Um movimento do livro de estoque em unidades (movimento_estoque). {@code delta} é negativo nas saídas (VENDA,
 * PERDA, AMOSTRA, ABERTURA_GARRAFA), positivo em ENTRADA, CANCELAMENTO e DEVOLUCAO e com qualquer sinal no AJUSTE.
 * {@code responsavel} é nulo quando o movimento não tem funcionário; {@code idEvento} só em venda,
 * cancelamento e devolução. {@code custoTotal}: valor em R$ congelado na gravação, só em PERDA e AMOSTRA (nulo
 * nos demais tipos e quando não havia custo confiável).
 */
public record MovimentoEstoqueDTO(
        Integer id,
        ProdutoRef produto,
        String tipo,
        Integer delta,
        Integer saldoAnterior,
        Integer saldoPosterior,
        ResponsavelDTO responsavel,
        String motivo,
        Integer idEvento,
        LocalDateTime criadoEm,
        BigDecimal custoTotal
) {

    public record ProdutoRef(Integer idProduto, String nome) {
    }

    public static MovimentoEstoqueDTO de(MovimentoEstoqueLinha l) {
        return new MovimentoEstoqueDTO(l.id(), new ProdutoRef(l.idProduto(), l.nomeProduto()), l.tipo().name(),
                l.delta(), l.saldoAnterior(), l.saldoPosterior(),
                l.idFuncionario() == null ? null : new ResponsavelDTO(l.idFuncionario(), l.nomeFuncionario()),
                l.motivo(), l.idEvento(), l.criadoEm(), l.custoTotal());
    }

    public static MovimentoEstoqueDTO de(MovimentoEstoque m, String nomeProduto, String nomeFuncionario) {
        return new MovimentoEstoqueDTO(m.getId(), new ProdutoRef(m.getIdProduto(), nomeProduto), m.getTipo().name(),
                m.getQuantidadeDelta(), m.getSaldoAnterior(), m.getSaldoPosterior(),
                m.getIdFuncionario() == null ? null : new ResponsavelDTO(m.getIdFuncionario(), nomeFuncionario),
                m.getMotivo(), m.getIdEvento(), m.getCriadoEm(), m.getCustoTotal());
    }
}
