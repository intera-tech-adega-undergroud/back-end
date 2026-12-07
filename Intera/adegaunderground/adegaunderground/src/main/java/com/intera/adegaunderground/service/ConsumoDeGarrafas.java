package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.StatusBebida;
import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import com.intera.adegaunderground.entity.TipoMovimentoVolume;
import com.intera.adegaunderground.entity.UnidadeBebida;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.repository.UnidadeBebidaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.function.Consumer;

/**
 * Consumo de ml das garrafas de um produto, compartilhado pela venda ({@link EventoService}) e pela perda/amostra
 * de drink pronto ({@link BaixaDeDrinkService}): a garrafa ABERTO mais antiga primeiro; acabando, abre a próxima
 * lacrada (FECHADO com ml &gt; 0): garrafa ABERTO, -1 unidade do produto (ABERTURA_GARRAFA), ABERTURA no livro de
 * ml e verificação do estoque mínimo. Sem lacrada, a venda cria uma garrafa "virtual" (estoque negativo é
 * permitido); a perda/amostra não, e quem chama confere o ml disponível antes.
 * <p>
 * Não é um bean: cada serviço cria a sua instância com os próprios repositórios (assim os testes existentes da
 * venda, que injetam os campos do {@code EventoService}, continuam valendo sem mudança).
 */
final class ConsumoDeGarrafas {

    private static final Logger logger = LoggerFactory.getLogger(ConsumoDeGarrafas.class);

    /**
     * Como a saída vai aos livros. {@code motivo} nulo usa a gravação sem motivo (a da venda);
     * {@code permiteGarrafaVirtual} só na venda.
     */
    record Saida(TipoMovimentoVolume tipo, Integer idEvento, Integer idFuncionario, String motivo,
                 boolean permiteGarrafaVirtual) {

        static Saida venda(Integer idEvento, Integer idFuncionario) {
            return new Saida(TipoMovimentoVolume.VENDA, idEvento, idFuncionario, null, true);
        }

        /** Perda ou amostra fora da venda: sem evento, com responsável e motivo, sem garrafa virtual. */
        static Saida baixaManual(TipoMovimentoVolume tipo, Integer idFuncionario, String motivo) {
            return new Saida(tipo, null, idFuncionario, motivo, false);
        }
    }

    private final UnidadeBebidaRepository unidadeBebidaRepository;
    private final ProdutoRepository produtoRepository;
    private final MovimentacaoEstoqueService movimentacaoEstoqueService;
    private final Consumer<Produto> verificarEstoque;

    ConsumoDeGarrafas(UnidadeBebidaRepository unidadeBebidaRepository, ProdutoRepository produtoRepository,
                      MovimentacaoEstoqueService movimentacaoEstoqueService, Consumer<Produto> verificarEstoque) {
        this.unidadeBebidaRepository = unidadeBebidaRepository;
        this.produtoRepository = produtoRepository;
        this.movimentacaoEstoqueService = movimentacaoEstoqueService;
        this.verificarEstoque = verificarEstoque;
    }

    /**
     * Consome {@code mlTotal} das garrafas de {@code produtoControle}. Cada consumo vai ao livro de volume com o
     * tipo da {@code saida} e {@code idProdutoVendido} (a dose ou o drink).
     */
    void consumir(Produto produtoControle, int mlTotal, Integer idProdutoVendido, Saida saida) {
        int mlRestante = mlTotal;
        while (mlRestante > 0) {
            // Leitura com trava (FOR UPDATE): outra venda simultânea espera esta terminar.
            UnidadeBebida unidade = unidadeBebidaRepository
                    .findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(
                            produtoControle.getIdProduto(), StatusBebida.ABERTO)
                    .orElse(null);

            if (unidade == null) {
                unidade = abrirGarrafa(produtoControle, saida);
            }

            int mlAntes = unidade.getMlAtual() == null ? 0 : unidade.getMlAtual();
            int consumido = Math.min(mlAntes, mlRestante);
            unidade.setMlAtual(mlAntes - consumido);
            mlRestante -= consumido;

            if (consumido > 0) {
                if (saida.motivo() == null) {
                    movimentacaoEstoqueService.registrarVolume(unidade, saida.tipo(), -consumido,
                            mlAntes, idProdutoVendido, saida.idEvento(), saida.idFuncionario());
                } else {
                    movimentacaoEstoqueService.registrarVolume(unidade, saida.tipo(), -consumido,
                            mlAntes, idProdutoVendido, saida.idEvento(), saida.idFuncionario(), saida.motivo());
                }
            }
            if (unidade.getMlAtual() <= 0) {
                unidade.setMlAtual(0);
                unidade.setStatus(StatusBebida.ESGOTADA);
                unidade.setEsgotadaEm(LocalDateTime.now());
            }
            unidadeBebidaRepository.save(unidade);
        }
    }

    /**
     * Abre uma garrafa: usa uma lacrada do estoque ou, se não houver e a saída permitir, cria uma unidade
     * "virtual" (estoque negativo é permitido na venda, que nunca é bloqueada por saldo).
     */
    private UnidadeBebida abrirGarrafa(Produto produtoControle, Saida saida) {
        UnidadeBebida unidade = unidadeBebidaRepository
                .findFirstByProduto_IdProdutoAndStatusAndMlAtualGreaterThanOrderByIdUnidadeBebidaAsc(
                        produtoControle.getIdProduto(), StatusBebida.FECHADO, 0)
                .orElse(null);

        if (unidade == null) {
            if (!saida.permiteGarrafaVirtual()) {
                // Quem chama confere o ml disponível antes; chegar aqui é inconsistência (a transação é desfeita).
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Não há garrafa lacrada de "
                        + produtoControle.getNome() + " (id " + produtoControle.getIdProduto() + ") para abrir.");
            }
            logger.warn("garrafa_virtual_criada produto={} evento={}", produtoControle.getIdProduto(), saida.idEvento());
            unidade = new UnidadeBebida();
            unidade.setProduto(produtoControle);
            unidade.setMlInicial(produtoControle.getVolumeMl());
            unidade.setMlAtual(produtoControle.getVolumeMl());
        }
        unidade.setStatus(StatusBebida.ABERTO);
        unidade.setAbertaEm(LocalDateTime.now());
        unidade = unidadeBebidaRepository.save(unidade);

        int saldoAnterior = produtoControle.getQtdUnidade();
        produtoControle.setQtdUnidade(Math.subtractExact(saldoAnterior, 1));
        produtoRepository.save(produtoControle);
        movimentacaoEstoqueService.registrarEstoque(produtoControle, TipoMovimentoEstoque.ABERTURA_GARRAFA,
                -1, saldoAnterior, saida.idEvento(), saida.idFuncionario());
        movimentacaoEstoqueService.registrarVolume(unidade, TipoMovimentoVolume.ABERTURA, 0,
                unidade.getMlAtual(), null, saida.idEvento(), saida.idFuncionario());
        verificarEstoque.accept(produtoControle);
        return unidade;
    }
}
