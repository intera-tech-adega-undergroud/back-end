package com.intera.adegaunderground.service;

import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.MovimentoVolumeDTO;
import com.intera.adegaunderground.dto.SaidaVolumeRequestDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.MovimentoVolume;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.StatusBebida;
import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import com.intera.adegaunderground.entity.TipoMovimentoVolume;
import com.intera.adegaunderground.entity.UnidadeBebida;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.MovimentoVolumeRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.repository.UnidadeBebidaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Garrafas (tbl_unidade_bebida) fora da venda: saída de ml por amostra ou perda (D-H), ajuste de ml pelo
 * cadastro (D-I), exclusão e a consulta dos movimentos. Toda mudança de ml fica no livro movimento_volume
 * com o usuário logado.
 */
@Service
public class UnidadeBebidaService {

    /** Motivo do AJUSTE do PUT quando o corpo não traz "motivo" (a migration 015 exige motivo não vazio). */
    public static final String MOTIVO_AJUSTE_PADRAO = "Ajuste manual de mlAtual";

    private final UnidadeBebidaRepository unidadeBebidaRepository;
    private final MovimentoVolumeRepository movimentoVolumeRepository;
    private final MovimentacaoEstoqueService movimentacaoEstoqueService;
    private final ProdutoRepository produtoRepository;
    private final FuncionarioRepository funcionarioRepository;
    private final EstoqueNotifier estoqueNotifier;

    public UnidadeBebidaService(UnidadeBebidaRepository unidadeBebidaRepository,
                                MovimentoVolumeRepository movimentoVolumeRepository,
                                MovimentacaoEstoqueService movimentacaoEstoqueService,
                                ProdutoRepository produtoRepository,
                                FuncionarioRepository funcionarioRepository,
                                EstoqueNotifier estoqueNotifier) {
        this.unidadeBebidaRepository = unidadeBebidaRepository;
        this.movimentoVolumeRepository = movimentoVolumeRepository;
        this.movimentacaoEstoqueService = movimentacaoEstoqueService;
        this.produtoRepository = produtoRepository;
        this.funcionarioRepository = funcionarioRepository;
        this.estoqueNotifier = estoqueNotifier;
    }

    /**
     * Amostra ou perda de ml (D-H). Garrafa ABERTO: baixa o ml. Garrafa FECHADO (D-M): abre como a venda faz
     * (ABERTURA no livro de ml, -1 unidade do produto como ABERTURA_GARRAFA) e depois registra a saída.
     * ESGOTADA = 409. Saída maior que o ml da garrafa = 409 sem abrir nada (tudo na mesma transação).
     * Travas na ordem da venda: produto e depois garrafa, para não dar deadlock com venda de dose que abre garrafa.
     * Se a garrafa zerar, passa a ESGOTADA.
     */
    @Transactional
    public MovimentoVolumeDTO registrarSaida(Integer idUnidade, SaidaVolumeRequestDTO dto) {
        Produto produto = unidadeBebidaRepository.findIdProduto(idUnidade)
                .flatMap(produtoRepository::findParaMovimentar)
                .orElse(null);
        UnidadeBebida unidade = travar(idUnidade);
        Funcionario ator = usuarioLogado();

        boolean lacrada = unidade.getStatus() == StatusBebida.FECHADO;
        if (!lacrada && unidade.getStatus() != StatusBebida.ABERTO) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Só é possível registrar amostra ou perda em garrafa aberta ou lacrada (esta está "
                            + (unidade.getStatus() == null ? "sem status" : unidade.getStatus().name()) + ").");
        }
        // Lacrada sem mlAtual usa o mlInicial (é o volume com que a garrafa abre).
        int mlAntes = unidade.getMlAtual() != null ? unidade.getMlAtual()
                : lacrada && unidade.getMlInicial() != null ? unidade.getMlInicial() : 0;
        if (dto.ml() > mlAntes) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A saída de " + dto.ml() + " ml é maior que o volume da garrafa (" + mlAntes + " ml).");
        }
        if (lacrada) {
            exigirProdutoDaGarrafa(unidade, produto);
            abrirGarrafa(unidade, produto, mlAntes, ator);
        }

        unidade.setMlAtual(mlAntes - dto.ml());
        if (unidade.getMlAtual() == 0) {
            unidade.setStatus(StatusBebida.ESGOTADA);
            unidade.setEsgotadaEm(LocalDateTime.now());
        }
        unidadeBebidaRepository.save(unidade);
        MovimentoVolume m = movimentacaoEstoqueService.registrarVolume(unidade, dto.tipo().movimento(), -dto.ml(),
                mlAntes, null, null, ator.getIdFuncionario(), dto.motivo().trim());
        return MovimentoVolumeDTO.de(m, ator.getNomeUsuario());
    }

    /**
     * A garrafa lacrada precisa de produto com saldo cadastrado, e ele tem de ser o produto já travado (se o
     * PUT trocou o produto da garrafa entre a leitura e a trava, 409 para tentar de novo). Validado antes de gravar.
     */
    private void exigirProdutoDaGarrafa(UnidadeBebida unidade, Produto travado) {
        Integer idDaGarrafa = unidade.getProduto() == null ? null : unidade.getProduto().getIdProduto();
        if (idDaGarrafa == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A garrafa lacrada não tem produto vinculado; não é possível abri-la.");
        }
        if (travado == null || !idDaGarrafa.equals(travado.getIdProduto())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A garrafa mudou de produto durante a operação. Tente novamente.");
        }
        if (travado.getQtdUnidade() == null) {
            throw new IllegalArgumentException("Produto sem quantidade de estoque cadastrada.");
        }
    }

    /**
     * Mesma abertura da venda (EventoService.abrirGarrafa): garrafa ABERTO, -1 unidade do produto
     * (ABERTURA_GARRAFA, estoque negativo permitido), ABERTURA com delta 0 no livro de ml e verificação do
     * estoque mínimo. Sem venda, os movimentos levam o usuário logado e id_evento nulo.
     */
    private void abrirGarrafa(UnidadeBebida unidade, Produto produto, int mlAtual, Funcionario ator) {
        unidade.setStatus(StatusBebida.ABERTO);
        unidade.setAbertaEm(LocalDateTime.now());
        unidade.setMlAtual(mlAtual);
        unidadeBebidaRepository.save(unidade);

        int saldoAnterior = produto.getQtdUnidade();
        produto.setQtdUnidade(Math.subtractExact(saldoAnterior, 1));
        produtoRepository.save(produto);
        movimentacaoEstoqueService.registrarEstoque(produto, TipoMovimentoEstoque.ABERTURA_GARRAFA,
                -1, saldoAnterior, null, ator.getIdFuncionario());
        movimentacaoEstoqueService.registrarVolume(unidade, TipoMovimentoVolume.ABERTURA, 0,
                mlAtual, null, null, ator.getIdFuncionario());
        if (produto.getQtdMinimo() != null && produto.getQtdUnidade() <= produto.getQtdMinimo()) {
            estoqueNotifier.notificarObservers(produto);
        }
    }

    /** Movimentos de ml da garrafa, do mais recente para o mais antigo. 404 se a garrafa não existe. */
    @Transactional(readOnly = true)
    public List<MovimentoVolumeDTO> movimentos(Integer idUnidade) {
        if (!unidadeBebidaRepository.existsById(idUnidade)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Garrafa não encontrada");
        }
        List<MovimentoVolume> movimentos = movimentoVolumeRepository.findByIdUnidadeBebidaOrderByIdDesc(idUnidade);
        List<Integer> ids = movimentos.stream().map(MovimentoVolume::getIdFuncionario)
                .filter(Objects::nonNull).distinct().toList();
        // Nomes numa consulta só.
        Map<Integer, String> nomes = ids.isEmpty() ? Map.of() : funcionarioRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Funcionario::getIdFuncionario, Funcionario::getNomeUsuario));
        return movimentos.stream()
                .map(m -> MovimentoVolumeDTO.de(m, m.getIdFuncionario() == null ? null : nomes.get(m.getIdFuncionario())))
                .toList();
    }

    /**
     * PUT do cadastro da garrafa (D-I, opção 2). Trava a garrafa; se o ml atual mudar, grava a diferença como
     * movimento AJUSTE com o usuário logado e o motivo do corpo (vazio = MOTIVO_AJUSTE_PADRAO). Sem diferença,
     * nenhum movimento.
     */
    @Transactional
    public UnidadeBebida atualizar(Integer idUnidade, UnidadeBebida dados) {
        UnidadeBebida unidade = travar(idUnidade);
        Produto produto = produto(dados);
        Integer mlAntes = unidade.getMlAtual();
        Integer mlDepois = dados.getMlAtual();

        unidade.setMlInicial(dados.getMlInicial());
        unidade.setMlAtual(mlDepois);
        unidade.setStatus(dados.getStatus());
        unidade.setProduto(produto);
        UnidadeBebida salva = unidadeBebidaRepository.save(unidade);

        int anterior = mlAntes == null ? 0 : mlAntes;
        if (mlDepois != null && mlDepois != anterior) {
            movimentacaoEstoqueService.registrarVolume(salva, TipoMovimentoVolume.AJUSTE, mlDepois - anterior,
                    anterior, null, null, usuarioLogado().getIdFuncionario(), motivoDoAjuste(dados.getMotivo()));
        }
        return salva;
    }

    /** Exclui a garrafa. Com movimentos registrados, 409: o livro de ml não pode perder a referência. */
    @Transactional
    public void excluir(Integer idUnidade) {
        if (!unidadeBebidaRepository.existsById(idUnidade)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Garrafa não encontrada");
        }
        if (movimentoVolumeRepository.existsByIdUnidadeBebida(idUnidade)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Esta garrafa tem movimentações de ml registradas e não pode ser excluída.");
        }
        unidadeBebidaRepository.deleteById(idUnidade);
    }

    static String motivoDoAjuste(String enviado) {
        return enviado == null || enviado.isBlank() ? MOTIVO_AJUSTE_PADRAO : enviado.trim();
    }

    private UnidadeBebida travar(Integer idUnidade) {
        return unidadeBebidaRepository.findParaMovimentar(idUnidade)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Garrafa não encontrada"));
    }

    private Produto produto(UnidadeBebida dados) {
        Integer id = dados.getProduto() == null ? null : dados.getProduto().getIdProduto();
        if (id == null) {
            throw new IllegalArgumentException("Informe produto.idProduto.");
        }
        return produtoRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado."));
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }
}
