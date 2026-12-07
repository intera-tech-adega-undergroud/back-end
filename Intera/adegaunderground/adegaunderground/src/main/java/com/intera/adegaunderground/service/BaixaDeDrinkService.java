package com.intera.adegaunderground.service;

import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.BaixaDrinkDTO;
import com.intera.adegaunderground.dto.BaixaDrinkRequestDTO;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Combo;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.StatusBebida;
import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import com.intera.adegaunderground.entity.TipoMovimentoVolume;
import com.intera.adegaunderground.entity.UnidadeBebida;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.ComboRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.repository.UnidadeBebidaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Perda ou amostra de DRINK pronto (POST /drinks/{id}/baixas). O drink não tem saldo próprio: saem os
 * INGREDIENTES pela composição cadastrada (tbl_combo), multiplicada pelo número de drinks.
 * <ul>
 *   <li>Linha em ml: quantidadeMl × drinks das garrafas do ingrediente ({@link ConsumoDeGarrafas}, mesma regra da
 *       venda, sem garrafa virtual), no livro de volume como PERDA/AMOSTRA com o drink como produto.</li>
 *   <li>Linha em unidades: quantidade × drinks do saldo do ingrediente, no livro de estoque como PERDA/AMOSTRA.
 *       Ingrediente dose (BEBIDA_FRACIONADA): sai o ml da garrafa de origem, como na venda.</li>
 * </ul>
 * Tudo ou nada: falta de qualquer ingrediente (unidades abaixo de zero ou ml maior que o das garrafas abertas e
 * lacradas) é 409 antes de gravar qualquer coisa; estoque negativo só existe na venda.
 * <p>
 * Travas na mesma disciplina da venda: produtos (drink, ingredientes e garrafas de origem) em ordem crescente de
 * id, depois as garrafas em ordem crescente de id.
 */
@Service
public class BaixaDeDrinkService {

    private static final Logger logger = LoggerFactory.getLogger(BaixaDeDrinkService.class);
    private static final int TAMANHO_MOTIVO = 255;

    private final ProdutoRepository produtoRepository;
    private final ComboRepository comboRepository;
    private final UnidadeBebidaRepository unidadeBebidaRepository;
    private final FuncionarioRepository funcionarioRepository;
    private final MovimentacaoEstoqueService movimentacaoEstoqueService;
    private final EstoqueNotifier estoqueNotifier;
    private final EntityManager entityManager;

    public BaixaDeDrinkService(ProdutoRepository produtoRepository, ComboRepository comboRepository,
                               UnidadeBebidaRepository unidadeBebidaRepository,
                               FuncionarioRepository funcionarioRepository,
                               MovimentacaoEstoqueService movimentacaoEstoqueService,
                               EstoqueNotifier estoqueNotifier, EntityManager entityManager) {
        this.produtoRepository = produtoRepository;
        this.comboRepository = comboRepository;
        this.unidadeBebidaRepository = unidadeBebidaRepository;
        this.funcionarioRepository = funcionarioRepository;
        this.movimentacaoEstoqueService = movimentacaoEstoqueService;
        this.estoqueNotifier = estoqueNotifier;
        this.entityManager = entityManager;
    }

    /**
     * Uma linha da composição já conferida: o que sai (ml ou unidades, já × drinks), de qual produto (a garrafa,
     * no caso da dose) e qual produto vai ao livro de volume (o drink; a dose, se for dose em unidades).
     */
    private record Linha(Produto ingrediente, Produto controle, boolean emMl, int quantidade,
                         Integer idProdutoNoLivro) {
    }

    @Transactional
    public BaixaDrinkDTO registrar(Integer idDrink, BaixaDrinkRequestDTO dto) {
        if (!UsuarioLogado.temPermissao(PermissaoCodigo.ESTOQUE_PERDAS)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para registrar "
                    + dto.tipo().name() + " (" + PermissaoCodigo.ESTOQUE_PERDAS + ").");
        }
        int drinks = dto.quantidade();
        if (drinks <= 0) {
            throw new IllegalArgumentException("A quantidade de drinks deve ser maior que zero.");
        }
        String motivo = dto.motivo() == null ? "" : dto.motivo().trim();
        if (motivo.isEmpty()) {
            throw new IllegalArgumentException("Informe o motivo.");
        }

        Produto drink = produtoRepository.findById(idDrink)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado."));
        if (categoria(drink) != CategoriaBebida.DRINK) {
            throw new IllegalArgumentException("O produto " + descrever(drink)
                    + " não é um DRINK. Para outros produtos, use a perda por produto ou por garrafa.");
        }
        List<Combo> composicao = new ArrayList<>(comboRepository.findByProdutoPai(drink));
        if (composicao.isEmpty()) {
            throw new IllegalArgumentException("Drink sem composição cadastrada: " + descrever(drink)
                    + ". Cadastre os ingredientes antes de registrar a baixa.");
        }
        composicao.sort(Comparator.comparing((Combo c) -> c.getProdutoFilho().getIdProduto()));

        // Travas: drink, ingredientes e garrafas de origem das doses, em ordem crescente de id.
        travarProdutos(drink, composicao);
        List<Linha> linhas = conferir(drink, composicao, drinks);

        // Garrafas de cada produto que perde ml, travadas em ordem de id, e o ml disponível nelas.
        Map<Integer, Integer> mlNecessario = new TreeMap<>();
        Map<Integer, Produto> produtoDoMl = new HashMap<>();
        for (Linha l : linhas) {
            if (l.emMl()) {
                mlNecessario.merge(l.controle().getIdProduto(), l.quantidade(), Math::addExact);
                produtoDoMl.put(l.controle().getIdProduto(), l.controle());
            }
        }
        exigirMlDisponivel(mlNecessario, produtoDoMl);
        exigirUnidadesDisponiveis(linhas);

        Funcionario ator = usuarioLogado();
        String motivoGravado = motivoDoLivro(drink, drinks, motivo);
        TipoMovimentoVolume tipoVolume = dto.tipo().movimento();
        TipoMovimentoEstoque tipoEstoque = TipoMovimentoEstoque.valueOf(dto.tipo().name());
        ConsumoDeGarrafas consumo = new ConsumoDeGarrafas(unidadeBebidaRepository, produtoRepository,
                movimentacaoEstoqueService, this::verificarEstoque);
        ConsumoDeGarrafas.Saida saida = ConsumoDeGarrafas.Saida.baixaManual(tipoVolume, ator.getIdFuncionario(),
                motivoGravado);

        List<BaixaDrinkDTO.Ingrediente> ingredientes = new ArrayList<>();
        List<Produto> baixadosEmUnidades = new ArrayList<>();
        for (Linha l : linhas) {
            Produto ingrediente = l.ingrediente();
            BaixaDrinkDTO.ProdutoRef ref = new BaixaDrinkDTO.ProdutoRef(ingrediente.getIdProduto(), ingrediente.getNome());
            if (l.emMl()) {
                consumo.consumir(l.controle(), l.quantidade(), l.idProdutoNoLivro(), saida);
                ingredientes.add(new BaixaDrinkDTO.Ingrediente(ref, "ML", l.quantidade(), null, null));
                continue;
            }
            int saldoAnterior = ingrediente.getQtdUnidade();
            int saldoPosterior = Math.subtractExact(saldoAnterior, l.quantidade());
            ingrediente.setQtdUnidade(saldoPosterior);
            produtoRepository.save(ingrediente);
            movimentacaoEstoqueService.registrarEstoque(ingrediente, tipoEstoque, Math.negateExact(l.quantidade()),
                    saldoAnterior, null, ator.getIdFuncionario(), motivoGravado);
            baixadosEmUnidades.add(ingrediente);
            ingredientes.add(new BaixaDrinkDTO.Ingrediente(ref, "UNIDADES", l.quantidade(), saldoAnterior,
                    saldoPosterior));
        }
        // Alerta de estoque mínimo dos ingredientes em unidades (as garrafas abertas já foram verificadas).
        baixadosEmUnidades.forEach(this::verificarEstoque);

        logger.info("baixa_drink drink={} tipo={} quantidade={} funcionario={}",
                drink.getIdProduto(), dto.tipo(), drinks, ator.getIdFuncionario());
        return new BaixaDrinkDTO(new BaixaDrinkDTO.ProdutoRef(drink.getIdProduto(), drink.getNome()),
                dto.tipo().name(), drinks, motivo, new BaixaDrinkDTO.Responsavel(ator.getNomeUsuario()),
                LocalDateTime.now(), ingredientes);
    }

    private void travarProdutos(Produto drink, List<Combo> composicao) {
        Map<Integer, Produto> alvo = new TreeMap<>();
        alvo.put(drink.getIdProduto(), drink);
        for (Combo c : composicao) {
            Produto ingrediente = c.getProdutoFilho();
            alvo.put(ingrediente.getIdProduto(), ingrediente);
            if (categoria(ingrediente) == CategoriaBebida.BEBIDA_FRACIONADA && ingrediente.getProdutoPai() != null) {
                alvo.put(ingrediente.getProdutoPai().getIdProduto(), ingrediente.getProdutoPai());
            }
        }
        for (Produto p : alvo.values()) {
            entityManager.refresh(p, LockModeType.PESSIMISTIC_WRITE);
        }
    }

    /** Confere cada linha (com os produtos já travados) e calcula o total a sair; 400 se algo estiver errado. */
    private List<Linha> conferir(Produto drink, List<Combo> composicao, int drinks) {
        List<Linha> linhas = new ArrayList<>();
        for (Combo c : composicao) {
            Produto ingrediente = c.getProdutoFilho();
            if (Boolean.FALSE.equals(ingrediente.getAtivo())) {
                throw new IllegalArgumentException("Produto excluído no drink " + descrever(drink)
                        + ": o ingrediente " + descrever(ingrediente)
                        + " foi excluído. Reative o ingrediente ou ajuste o drink antes de registrar a baixa.");
            }
            CategoriaBebida categoria = categoria(ingrediente);
            if (categoria == null || categoria == CategoriaBebida.COMBO || categoria == CategoriaBebida.DRINK) {
                throw new IllegalArgumentException("O ingrediente " + descrever(ingrediente) + " do drink "
                        + descrever(drink) + " não pode ser baixado (combo, drink ou sem categoria).");
            }
            if (c.getQuantidadeMl() != null) {
                if (c.getQuantidadeMl() <= 0 || ingrediente.getVolumeMl() == null || ingrediente.getVolumeMl() <= 0) {
                    throw new IllegalArgumentException("Ingrediente em ml do drink " + descrever(drink)
                            + " precisa de ml e de garrafa com volume maiores que zero: " + descrever(ingrediente) + ".");
                }
                exigirSaldoCadastrado(ingrediente);
                linhas.add(new Linha(ingrediente, ingrediente, true, Math.multiplyExact(c.getQuantidadeMl(), drinks),
                        drink.getIdProduto()));
                continue;
            }
            if (c.getQuantidade() == null || c.getQuantidade() <= 0) {
                throw new IllegalArgumentException("Ingrediente do drink " + descrever(drink)
                        + " sem quantidade: " + descrever(ingrediente) + ".");
            }
            int unidades = Math.multiplyExact(c.getQuantidade(), drinks);
            if (categoria == CategoriaBebida.BEBIDA_FRACIONADA) {
                // Dose: sai volumeMl × doses da garrafa de origem (ou da própria dose, sem origem), como na venda.
                Produto garrafa = ingrediente.getProdutoPai() != null ? ingrediente.getProdutoPai() : ingrediente;
                if (ingrediente.getVolumeMl() == null || ingrediente.getVolumeMl() <= 0
                        || garrafa.getVolumeMl() == null || garrafa.getVolumeMl() <= 0) {
                    throw new IllegalArgumentException("A dose " + descrever(ingrediente) + " do drink "
                            + descrever(drink) + " precisa de volume e de garrafa de origem com volume maiores que zero.");
                }
                exigirSaldoCadastrado(garrafa);
                linhas.add(new Linha(ingrediente, garrafa, true, Math.multiplyExact(ingrediente.getVolumeMl(), unidades),
                        ingrediente.getIdProduto()));
                continue;
            }
            exigirSaldoCadastrado(ingrediente);
            linhas.add(new Linha(ingrediente, ingrediente, false, unidades, null));
        }
        return linhas;
    }

    /** 409 se as garrafas abertas e lacradas de algum produto não somarem o ml necessário (sem garrafa virtual). */
    private void exigirMlDisponivel(Map<Integer, Integer> mlNecessario, Map<Integer, Produto> produtos) {
        if (mlNecessario.isEmpty()) {
            return;
        }
        List<UnidadeBebida> garrafas = unidadeBebidaRepository.findByProduto_IdProdutoInAndStatusInOrderByIdUnidadeBebidaAsc(
                mlNecessario.keySet(), List.of(StatusBebida.ABERTO, StatusBebida.FECHADO));
        Map<Integer, Integer> disponivel = new HashMap<>();
        for (UnidadeBebida g : garrafas) {
            int ml = g.getMlAtual() == null ? 0 : Math.max(g.getMlAtual(), 0);
            disponivel.merge(g.getProduto().getIdProduto(), ml, Math::addExact);
        }
        for (Map.Entry<Integer, Integer> e : mlNecessario.entrySet()) {
            int tem = disponivel.getOrDefault(e.getKey(), 0);
            if (tem < e.getValue()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Falta " + descrever(produtos.get(e.getKey()))
                        + ": são necessários " + e.getValue() + " ml e as garrafas abertas e lacradas somam " + tem
                        + " ml (faltam " + (e.getValue() - tem) + " ml).");
            }
        }
    }

    /** 409 se alguma linha em unidades deixar o saldo do ingrediente abaixo de zero. */
    private static void exigirUnidadesDisponiveis(List<Linha> linhas) {
        for (Linha l : linhas) {
            if (l.emMl()) {
                continue;
            }
            int saldo = l.ingrediente().getQtdUnidade();
            if (saldo < l.quantidade()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Falta " + descrever(l.ingrediente())
                        + ": são necessárias " + l.quantidade() + " unidade(s) e o saldo é " + saldo + " (faltam "
                        + (l.quantidade() - Math.max(saldo, 0)) + "). Estoque negativo só é permitido na venda.");
            }
        }
    }

    private static void exigirSaldoCadastrado(Produto produto) {
        if (produto.getQtdUnidade() == null) {
            throw new IllegalArgumentException("Produto sem quantidade de estoque cadastrada: " + descrever(produto) + ".");
        }
    }

    /** "Drink &lt;nome&gt; x&lt;qtd&gt;: &lt;motivo&gt;", cortado em 255 caracteres (tamanho da coluna motivo). */
    static String motivoDoLivro(Produto drink, int drinks, String motivo) {
        String texto = "Drink " + drink.getNome() + " x" + drinks + ": " + motivo;
        return texto.length() <= TAMANHO_MOTIVO ? texto : texto.substring(0, TAMANHO_MOTIVO);
    }

    private void verificarEstoque(Produto produto) {
        if (produto.getQtdMinimo() != null && produto.getQtdUnidade() != null
                && produto.getQtdUnidade() <= produto.getQtdMinimo()) {
            estoqueNotifier.notificarObservers(produto);
        }
    }

    private static CategoriaBebida categoria(Produto produto) {
        return produto.getCategoria() == null ? null : produto.getCategoria().getCategoria();
    }

    private static String descrever(Produto produto) {
        return "\"" + produto.getNome() + "\" (id " + produto.getIdProduto() + ")";
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }
}
