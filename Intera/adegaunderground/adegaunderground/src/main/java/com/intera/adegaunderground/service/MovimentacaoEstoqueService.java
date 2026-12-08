package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.repository.MovimentoEstoqueRepository;
import com.intera.adegaunderground.repository.MovimentoVolumeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Grava os livros de movimentação (estoque em unidades e volume em ml). Não decide nada sobre
 * saldo: o estoque negativo continua permitido e a venda nunca é bloqueada por ele.
 * Deve ser chamado dentro da transação da venda.
 * <p>
 * PERDA e AMOSTRA levam o valor em R$ congelado ({@code custo_total}, migration 023), calculado aqui para que
 * todo ponto de gravação o preencha: no livro de unidades, {@link CustoItemVenda#custoDeUnidades} do produto ×
 * |delta|; no de volume, {@link CustoItemVenda#custoDeMl} do produto da garrafa × |mlDelta|. Nos demais tipos
 * (venda, ajuste, entrada, abertura, cancelamento, devolução) o valor fica nulo.
 */
@Service
public class MovimentacaoEstoqueService {

    @Autowired
    private MovimentoEstoqueRepository estoqueRepository;

    @Autowired
    private MovimentoVolumeRepository volumeRepository;

    public void registrarEstoque(Produto produto, TipoMovimentoEstoque tipo, int delta, int saldoAnterior,
                                 Integer idEvento, Integer idFuncionario) {
        registrarEstoque(produto, tipo, delta, saldoAnterior, idEvento, idFuncionario, null);
    }

    /** Igual ao anterior, com motivo (entrada, perda, amostra, ajuste); devolve o movimento gravado. */
    public MovimentoEstoque registrarEstoque(Produto produto, TipoMovimentoEstoque tipo, int delta,
                                             int saldoAnterior, Integer idEvento, Integer idFuncionario,
                                             String motivo) {
        MovimentoEstoque m = new MovimentoEstoque();
        m.setIdProduto(produto.getIdProduto());
        m.setTipo(tipo);
        m.setQuantidadeDelta(delta);
        m.setSaldoAnterior(saldoAnterior);
        m.setSaldoPosterior(Math.addExact(saldoAnterior, delta));
        m.setIdEvento(idEvento);
        m.setIdFuncionario(idFuncionario);
        m.setMotivo(motivo);
        if (tipo == TipoMovimentoEstoque.PERDA || tipo == TipoMovimentoEstoque.AMOSTRA) {
            m.setCustoTotal(CustoItemVenda.custoDeUnidades(produto, Math.absExact(delta)));
        }
        // PERDA, AMOSTRA e AJUSTE exigem funcionário e motivo (mesma regra do CHECK de movimento_volume).
        m.exigirResponsavel();
        return estoqueRepository.save(m);
    }

    public void registrarVolume(UnidadeBebida unidade, TipoMovimentoVolume tipo, int mlDelta, int mlAnterior,
                                Integer idProdutoVendido, Integer idEvento, Integer idFuncionario) {
        registrarVolume(unidade, tipo, mlDelta, mlAnterior, idProdutoVendido, idEvento, idFuncionario, null);
    }

    /** Igual ao anterior, com motivo (amostra, perda, ajuste); devolve o movimento gravado. */
    public MovimentoVolume registrarVolume(UnidadeBebida unidade, TipoMovimentoVolume tipo, int mlDelta,
                                           int mlAnterior, Integer idProdutoVendido, Integer idEvento,
                                           Integer idFuncionario, String motivo) {
        MovimentoVolume m = new MovimentoVolume();
        m.setIdUnidadeBebida(unidade.getIdUnidadeBebida());
        m.setTipo(tipo);
        m.setMlDelta(mlDelta);
        m.setMlAnterior(mlAnterior);
        m.setMlPosterior(mlAnterior + mlDelta);
        m.setIdProdutoVendido(idProdutoVendido);
        m.setIdEvento(idEvento);
        m.setIdFuncionario(idFuncionario);
        m.setMotivo(motivo);
        if (tipo == TipoMovimentoVolume.PERDA || tipo == TipoMovimentoVolume.AMOSTRA) {
            m.setCustoTotal(CustoItemVenda.custoDeMl(unidade.getProduto(), Math.absExact(mlDelta)));
        }
        // PERDA, AMOSTRA e AJUSTE exigem funcionário e motivo (CHECK da migration 015).
        m.exigirResponsavel();
        return volumeRepository.save(m);
    }
}
