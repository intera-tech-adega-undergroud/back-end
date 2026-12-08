package com.intera.adegaunderground.service;

import com.intera.adegaunderground.cache.DashboardDadosAlteradosEvent;
import com.intera.adegaunderground.entity.EventoComboItem;
import com.intera.adegaunderground.repository.EventoComboItemRepository;
import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.DevolucaoParcialRequestDTO;
import com.intera.adegaunderground.dto.ItemDevolucaoRequestDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Devolução PARCIAL de uma venda (migration 012). A venda continua CONCLUIDA; cada devolução guarda os itens,
 * quem fez, quando, o motivo e a forma de reembolso.
 *
 * <p>Regras (ANDAMENTO do repositório database, Tarefa 3, e decisões do dev):
 * <ol>
 *   <li>Quantidade devolvida (somando as devoluções anteriores) não passa da vendida, por produto; só produto
 *       que está na venda. A venda é travada antes da soma, para duas devoluções simultâneas não passarem juntas.</li>
 *   <li>Soma dos {@code itens[].valor} = {@code valorTotal} (D-E opção 1: validada aqui).</li>
 *   <li>Venda CANCELADA não aceita devolução parcial.</li>
 *   <li>Reembolso em dinheiro: DEVOLUCAO_DINHEIRO no caixa informado, com id_evento e id_devolucao, limitado ao
 *       dinheiro em caixa. Outras formas eletrônicas não mexem no caixa.</li>
 *   <li>Reembolso em fiado: abate o saldo devedor do cliente da venda, se o saldo cobrir o valor (D-F, opção 1,
 *       em {@link SaldoDevedorService}).</li>
 *   <li>{@code retornaEstoque}: unidade volta como DEVOLUCAO em movimento_estoque; dose devolve o ml às
 *       garrafas de onde saiu (movimento_volume CANCELAMENTO). Combo e DRINK devolvem cada componente pela
 *       composição gravada na venda (evento_combo_item): linha em unidades como unidade (ou dose), linha em ml do
 *       drink como ml às garrafas daquele ingrediente que o drink consumiu. Sem {@code retornaEstoque}, nada no
 *       estoque.</li>
 * </ol>
 *
 * <p>Travas, na mesma ordem da venda e do cancelamento: venda (exclusiva) → caixa (exclusiva, como a sangria) →
 * produtos em ordem de id → garrafas em ordem de id → cliente (por último, como na venda, que grava o saldo
 * no fim).
 */
@Service
public class DevolucaoParcialService {

    private static final Logger logger = LoggerFactory.getLogger(DevolucaoParcialService.class);

    private final EventoRepository eventoRepository;
    private final ItemEventoRepository itemEventoRepository;
    private final DevolucaoRepository devolucaoRepository;
    private final FormaPagamentoRepository formaPagamentoRepository;
    private final MovimentoVolumeRepository movimentoVolumeRepository;
    private final ProdutoRepository produtoRepository;
    private final UnidadeBebidaRepository unidadeBebidaRepository;
    private final SaldoDevedorService saldoDevedorService;
    private final FuncionarioRepository funcionarioRepository;
    private final MovimentacaoEstoqueService movimentacaoEstoqueService;
    private final CaixaService caixaService;
    private final EntityManager entityManager;
    private final EventoComboItemRepository eventoComboItemRepository;

    /** Avisa o cache do dashboard (limpo após o commit). Instanciado sem Spring (testes), não faz nada. */
    @Autowired
    private ApplicationEventPublisher eventos = evento -> { };

    public DevolucaoParcialService(EventoRepository eventoRepository, ItemEventoRepository itemEventoRepository,
                                   DevolucaoRepository devolucaoRepository,
                                   FormaPagamentoRepository formaPagamentoRepository,
                                   MovimentoVolumeRepository movimentoVolumeRepository,
                                   ProdutoRepository produtoRepository,
                                   UnidadeBebidaRepository unidadeBebidaRepository,
                                   SaldoDevedorService saldoDevedorService,
                                   FuncionarioRepository funcionarioRepository,
                                   MovimentacaoEstoqueService movimentacaoEstoqueService,
                                   CaixaService caixaService,
                                   EntityManager entityManager,
                                   EventoComboItemRepository eventoComboItemRepository) {
        this.eventoRepository = eventoRepository;
        this.itemEventoRepository = itemEventoRepository;
        this.devolucaoRepository = devolucaoRepository;
        this.formaPagamentoRepository = formaPagamentoRepository;
        this.movimentoVolumeRepository = movimentoVolumeRepository;
        this.produtoRepository = produtoRepository;
        this.unidadeBebidaRepository = unidadeBebidaRepository;
        this.saldoDevedorService = saldoDevedorService;
        this.funcionarioRepository = funcionarioRepository;
        this.movimentacaoEstoqueService = movimentacaoEstoqueService;
        this.caixaService = caixaService;
        this.entityManager = entityManager;
        this.eventoComboItemRepository = eventoComboItemRepository;
    }

    @Transactional
    public Devolucao registrar(Integer idEvento, DevolucaoParcialRequestDTO dto) {
        // Travas PRIMEIRO, antes de qualquer leitura comum (o snapshot do MySQL esconderia o que foi confirmado
        // enquanto esperávamos): a venda serializa devoluções da mesma venda; o caixa, sangrias e devoluções nele.
        Evento venda = eventoRepository.findParaCancelar(idEvento)
                .filter(e -> e.getTipo() == TipoEvento.VENDA)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Venda não encontrada"));
        Caixa caixa = caixaService.travarParaDevolucao(dto.idCaixa());

        if (venda.getStatus() == StatusVenda.CANCELADA) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Esta venda foi cancelada e não aceita devolução parcial.");
        }
        if (caixa.getStatus() != StatusCaixa.ABERTO) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Este caixa está fechado. Faça a devolução num caixa aberto.");
        }
        Funcionario ator = usuarioLogado();
        String motivo = dto.motivo().trim();
        FormaPagamento forma = formaPagamentoRepository
                .findByCodigoAndAtivoTrue(dto.formaReembolso().trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new IllegalArgumentException("Forma de reembolso inválida: " + dto.formaReembolso()));

        BigDecimal valorTotal = dto.valorTotal().setScale(2, RoundingMode.HALF_UP);
        BigDecimal somaItens = dto.itens().stream()
                .map(i -> i.valor().setScale(2, RoundingMode.HALF_UP))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (somaItens.compareTo(valorTotal) != 0) {
            throw new IllegalArgumentException("A soma dos itens (R$ " + somaItens
                    + ") precisa ser igual ao valor total da devolução (R$ " + valorTotal + ").");
        }

        Map<Integer, ItemVenda> vendidos = itensVendidos(idEvento);
        Map<Integer, Integer> pedidos = new TreeMap<>();
        for (ItemDevolucaoRequestDTO i : dto.itens()) {
            if (!vendidos.containsKey(i.idProduto())) {
                throw new IllegalArgumentException("O produto " + i.idProduto() + " não faz parte desta venda.");
            }
            pedidos.merge(i.idProduto(), i.quantidade(), Math::addExact);
        }
        Map<Integer, Integer> jaDevolvidos = new HashMap<>();
        for (Object[] row : devolucaoRepository.quantidadesDevolvidas(idEvento)) {
            jaDevolvidos.put((Integer) row[0], ((Number) row[1]).intValue());
        }
        for (Map.Entry<Integer, Integer> e : pedidos.entrySet()) {
            int vendido = vendidos.get(e.getKey()).quantidade();
            int anterior = jaDevolvidos.getOrDefault(e.getKey(), 0);
            if (anterior + e.getValue() > vendido) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Produto " + e.getKey() + ": vendido "
                        + vendido + ", já devolvido " + anterior + "; não dá para devolver mais " + e.getValue() + ".");
            }
        }
        if (venda.getTotal() != null
                && devolucaoRepository.valorDevolvido(idEvento).add(valorTotal).compareTo(venda.getTotal()) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "O total devolvido passaria do total da venda (R$ " + venda.getTotal() + ").");
        }
        boolean reembolsoFiado = Boolean.TRUE.equals(forma.getGeraSaldoDevedor()) && valorTotal.signum() > 0;
        if (reembolsoFiado && venda.getCliente() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Reembolso em fiado exige uma venda com cliente.");
        }

        // Item 15: combo de volta ao estoque exige a composição gravada na venda; conferido antes de gravar nada.
        List<EventoComboItem> composicao = composicaoParaDevolver(idEvento, dto.itens(), vendidos);

        Devolucao devolucao = new Devolucao();
        devolucao.setIdEvento(idEvento);
        devolucao.setCaixa(caixa);
        devolucao.setFuncionario(ator);
        devolucao.setFormaReembolso(forma);
        devolucao.setMotivo(motivo);
        devolucao.setValorTotal(valorTotal);
        devolucao.setCriadoEm(LocalDateTime.now());
        for (ItemDevolucaoRequestDTO i : dto.itens()) {
            DevolucaoItem item = new DevolucaoItem();
            item.setIdProduto(i.idProduto());
            item.setQuantidade(i.quantidade());
            item.setValor(i.valor().setScale(2, RoundingMode.HALF_UP));
            item.setRetornaEstoque(i.retornaEstoque());
            devolucao.adicionarItem(item);
        }
        devolucao = devolucaoRepository.save(devolucao);

        if (Boolean.TRUE.equals(forma.getEhDinheiro()) && valorTotal.signum() > 0) {
            caixaService.registrarDevolucaoDinheiro(caixa, idEvento, devolucao.getIdDevolucao(), valorTotal, motivo, ator);
        }
        devolverAoEstoque(venda, dto.itens(), vendidos, composicao, ator);
        if (reembolsoFiado) {
            saldoDevedorService.abater(venda.getCliente().getIdCliente(), valorTotal, "reembolsar em fiado");
        }

        logger.info("devolucao_parcial devolucao={} evento={} funcionario={} forma={} valor={}",
                devolucao.getIdDevolucao(), idEvento, ator.getIdFuncionario(), forma.getCodigo(), valorTotal);
        eventos.publishEvent(new DashboardDadosAlteradosEvent(DashboardDadosAlteradosEvent.DEVOLUCAO_PARCIAL));
        return devolucao;
    }

    /** Produto vendido e quantidade total dele na venda (a venda pode ter mais de uma linha do mesmo produto). */
    record ItemVenda(Produto produto, int quantidade) {
    }

    private Map<Integer, ItemVenda> itensVendidos(Integer idEvento) {
        Map<Integer, ItemVenda> vendidos = new HashMap<>();
        for (ItemEvento item : itemEventoRepository.findItensDaVenda(idEvento)) {
            vendidos.merge(item.getProduto().getIdProduto(), new ItemVenda(item.getProduto(), item.getQuantidade()),
                    (a, b) -> new ItemVenda(a.produto(), Math.addExact(a.quantidade(), b.quantidade())));
        }
        if (vendidos.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Esta venda não tem itens registrados.");
        }
        return vendidos;
    }

    /**
     * Composição dos combos e drinks da venda, se algum deles volta ao estoque (senão, lista vazia sem
     * consulta). Venda antiga, sem a composição gravada (combo antes da migration 019; drink vendido antes da
     * baixa por composição): 409 com mensagem clara.
     */
    private List<EventoComboItem> composicaoParaDevolver(Integer idEvento, List<ItemDevolucaoRequestDTO> itens,
                                                        Map<Integer, ItemVenda> vendidos) {
        List<Integer> comComposicao = itens.stream()
                .filter(i -> i.retornaEstoque() && temComposicao(categoria(vendidos, i.idProduto())))
                .map(ItemDevolucaoRequestDTO::idProduto).distinct().toList();
        if (comComposicao.isEmpty()) {
            return List.of();
        }
        List<EventoComboItem> composicao = eventoComboItemRepository.findByIdEvento(idEvento);
        for (Integer id : comComposicao) {
            if (composicao.stream().noneMatch(c -> c.getIdCombo().equals(id))) {
                String tipo = categoria(vendidos, id) == CategoriaBebida.DRINK ? "drink" : "combo";
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Esta venda é anterior ao registro da"
                        + " composição do " + tipo + " " + id + " e não dá para saber o que voltaria ao estoque."
                        + " Registre o " + tipo + " com retornaEstoque=false.");
            }
        }
        return composicao;
    }

    private static CategoriaBebida categoria(Map<Integer, ItemVenda> vendidos, Integer idProduto) {
        return vendidos.get(idProduto).produto().getCategoria().getCategoria();
    }

    private static boolean temComposicao(CategoriaBebida categoria) {
        return categoria == CategoriaBebida.COMBO || categoria == CategoriaBebida.DRINK;
    }

    /** ml de um ingrediente (garrafa) a devolver para um drink. */
    private record MlDeIngrediente(Integer idDrink, Integer idIngrediente) {
    }

    private void devolverAoEstoque(Evento venda, List<ItemDevolucaoRequestDTO> itens, Map<Integer, ItemVenda> vendidos,
                                   List<EventoComboItem> composicao, Funcionario ator) {
        Map<Integer, Integer> unidades = new TreeMap<>();
        Map<Integer, Integer> doses = new TreeMap<>();
        Map<MlDeIngrediente, Integer> mlDrinks = new LinkedHashMap<>();
        Integer idEvento = venda.getIdEvento();
        // Doses vendidas por produto (avulsas + dentro de combos, e doses em unidades dentro de drinks, que a
        // venda também baixa com a própria dose no livro): base do ml por dose do livro. Linhas em ml de drink
        // ficam de fora (o livro as grava com o drink como produto vendido).
        Map<Integer, Integer> dosesVendidas = new HashMap<>();
        vendidos.forEach((id, v) -> dosesVendidas.put(id, v.quantidade()));
        for (EventoComboItem c : composicao) {
            if (c.getQuantidadeMl() == null) {
                dosesVendidas.merge(c.getIdComponente(), c.getQuantidadeTotal(), Math::addExact);
            }
        }
        for (ItemDevolucaoRequestDTO i : itens) {
            if (!i.retornaEstoque()) {
                continue;
            }
            CategoriaBebida categoria = vendidos.get(i.idProduto()).produto().getCategoria().getCategoria();
            if (categoria == CategoriaBebida.DRINK) {
                // Só pela composição GRAVADA na venda, nunca pelo cadastro atual do drink.
                for (EventoComboItem c : composicao) {
                    if (!c.getIdCombo().equals(i.idProduto())) {
                        continue;
                    }
                    if (c.getQuantidadeMl() != null) {
                        mlDrinks.merge(new MlDeIngrediente(i.idProduto(), c.getIdComponente()),
                                Math.multiplyExact(c.getQuantidadeMl(), i.quantidade()), Math::addExact);
                        continue;
                    }
                    Produto ingrediente = produtoRepository.findById(c.getIdComponente())
                            .orElseThrow(() -> new IllegalStateException("Ingrediente do drink não encontrado: "
                                    + c.getIdComponente()));
                    CategoriaBebida catIngrediente = ingrediente.getCategoria().getCategoria();
                    if (temComposicao(catIngrediente)) {
                        throw new IllegalStateException("Combo ou drink dentro de drink não é suportado: "
                                + c.getIdComponente());
                    }
                    int quantidade = Math.multiplyExact(c.getQuantidadePorCombo(), i.quantidade());
                    (catIngrediente == CategoriaBebida.BEBIDA_FRACIONADA ? doses : unidades)
                            .merge(c.getIdComponente(), quantidade, Math::addExact);
                }
                continue;
            }
            if (categoria == CategoriaBebida.COMBO) {
                // Item 15: componentes proporcionais aos combos devolvidos, pela composição GRAVADA na venda
                // (evento_combo_item), nunca pelo cadastro atual. O limite de combos devolvidos (já conferido)
                // impede devolver o mesmo componente duas vezes.
                List<EventoComboItem> doCombo = composicao.stream()
                        .filter(c -> c.getIdCombo().equals(i.idProduto())).toList();
                for (EventoComboItem c : doCombo) {
                    Produto componente = produtoRepository.findById(c.getIdComponente())
                            .orElseThrow(() -> new IllegalStateException("Componente do combo não encontrado: "
                                    + c.getIdComponente()));
                    CategoriaBebida catComponente = componente.getCategoria().getCategoria();
                    if (catComponente == CategoriaBebida.COMBO) {
                        throw new IllegalStateException("Combo dentro de combo não é suportado: " + c.getIdComponente());
                    }
                    int quantidade = Math.multiplyExact(c.getQuantidadePorCombo(), i.quantidade());
                    boolean fracionado = catComponente == CategoriaBebida.BEBIDA_FRACIONADA
                            || catComponente == CategoriaBebida.DRINK;
                    (fracionado ? doses : unidades).merge(c.getIdComponente(), quantidade, Math::addExact);
                }
                continue;
            }
            boolean fracionado = categoria == CategoriaBebida.BEBIDA_FRACIONADA;
            (fracionado ? doses : unidades).merge(i.idProduto(), i.quantidade(), Math::addExact);
        }

        for (Map.Entry<Integer, Integer> e : unidades.entrySet()) {
            Produto produto = produtoRepository.findById(e.getKey())
                    .orElseThrow(() -> new IllegalStateException("Produto da venda não encontrado: " + e.getKey()));
            entityManager.refresh(produto, LockModeType.PESSIMISTIC_WRITE);
            int saldoAnterior = produto.getQtdUnidade();
            produto.setQtdUnidade(Math.addExact(saldoAnterior, e.getValue()));
            produtoRepository.save(produto);
            movimentacaoEstoqueService.registrarEstoque(produto, TipoMovimentoEstoque.DEVOLUCAO, e.getValue(),
                    saldoAnterior, idEvento, ator.getIdFuncionario());
        }
        if (doses.isEmpty() && mlDrinks.isEmpty()) {
            return;
        }

        // ml por garrafa a devolver, calculado para todas as doses e drinks antes de travar as garrafas em
        // ordem de id. Chave interna: produto vendido no livro (a dose ou o drink).
        List<MovimentoVolume> livro = movimentoVolumeRepository.findByIdEventoOrderByIdAsc(idEvento);
        Map<Integer, Map<Integer, Integer>> porGarrafa = new TreeMap<>();
        for (Map.Entry<Integer, Integer> e : doses.entrySet()) {
            Map<Integer, Integer> alocacao = alocarMl(livro, e.getKey(), dosesVendidas.get(e.getKey()), e.getValue());
            alocacao.forEach((garrafa, ml) -> porGarrafa.computeIfAbsent(garrafa, k -> new TreeMap<>())
                    .merge(e.getKey(), ml, Math::addExact));
        }
        if (!mlDrinks.isEmpty()) {
            Map<Integer, Integer> produtoDaGarrafa = produtoDasGarrafasDosDrinks(livro, mlDrinks.keySet());
            for (Map.Entry<MlDeIngrediente, Integer> e : mlDrinks.entrySet()) {
                Integer idDrink = e.getKey().idDrink();
                Map<Integer, Integer> alocacao = alocarMlIngrediente(livro, idDrink, e.getKey().idIngrediente(),
                        produtoDaGarrafa, e.getValue());
                alocacao.forEach((garrafa, ml) -> porGarrafa.computeIfAbsent(garrafa, k -> new TreeMap<>())
                        .merge(idDrink, ml, Math::addExact));
            }
        }
        for (Map.Entry<Integer, Map<Integer, Integer>> g : porGarrafa.entrySet()) {
            UnidadeBebida unidade = entityManager.find(UnidadeBebida.class, g.getKey(), LockModeType.PESSIMISTIC_WRITE);
            if (unidade == null) {
                throw new IllegalStateException("Garrafa da venda não encontrada: " + g.getKey());
            }
            for (Map.Entry<Integer, Integer> porProduto : g.getValue().entrySet()) {
                int ml = porProduto.getValue();
                int mlAntes = unidade.getMlAtual() == null ? 0 : unidade.getMlAtual();
                unidade.setMlAtual(Math.addExact(mlAntes, ml));
                movimentacaoEstoqueService.registrarVolume(unidade, TipoMovimentoVolume.CANCELAMENTO, ml, mlAntes,
                        porProduto.getKey(), idEvento, ator.getIdFuncionario());
            }
            if (unidade.getStatus() == StatusBebida.ESGOTADA && unidade.getMlAtual() > 0) {
                unidade.setStatus(StatusBebida.ABERTO);
                unidade.setEsgotadaEm(null);
            }
            unidadeBebidaRepository.save(unidade);
        }
    }

    /**
     * Quanto ml de cada garrafa volta para {@code quantidade} doses de {@code idProduto}. O ml por dose vem do
     * que a venda realmente consumiu (livro), não do cadastro atual. Devolve primeiro para a garrafa consumida
     * por último, descontando o que devoluções anteriores desta venda já devolveram a cada garrafa.
     */
    static Map<Integer, Integer> alocarMl(List<MovimentoVolume> livro, Integer idProduto, int vendido, int quantidade) {
        Map<Integer, Integer> consumido = new LinkedHashMap<>();
        Map<Integer, Integer> devolvido = new HashMap<>();
        List<MovimentoVolume> ordem = new ArrayList<>(livro);
        ordem.sort(Comparator.comparing(MovimentoVolume::getId).reversed());
        for (MovimentoVolume m : ordem) {
            if (!idProduto.equals(m.getIdProdutoVendido())) {
                continue;
            }
            if (m.getTipo() == TipoMovimentoVolume.VENDA) {
                consumido.merge(m.getIdUnidadeBebida(), Math.negateExact(m.getMlDelta()), Math::addExact);
            } else if (m.getTipo() == TipoMovimentoVolume.CANCELAMENTO) {
                devolvido.merge(m.getIdUnidadeBebida(), m.getMlDelta(), Math::addExact);
            }
        }
        int totalConsumido = consumido.values().stream().mapToInt(Integer::intValue).sum();
        if (totalConsumido == 0 || totalConsumido % vendido != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Não foi possível calcular o ml por dose do produto "
                    + idProduto + " nesta venda; registre a devolução com retornaEstoque=false.");
        }
        int restante = Math.multiplyExact(totalConsumido / vendido, quantidade);
        Map<Integer, Integer> alocacao = new TreeMap<>();
        for (Map.Entry<Integer, Integer> g : consumido.entrySet()) {
            int disponivel = g.getValue() - devolvido.getOrDefault(g.getKey(), 0);
            int ml = Math.min(Math.max(disponivel, 0), restante);
            if (ml > 0) {
                alocacao.put(g.getKey(), ml);
                restante -= ml;
            }
            if (restante == 0) {
                break;
            }
        }
        if (restante > 0) {
            throw new IllegalStateException("ml devolvido passaria do consumido na venda (produto " + idProduto + ").");
        }
        return alocacao;
    }

    /** Produto (ingrediente) de cada garrafa que algum dos drinks devolvidos consumiu nesta venda. */
    private Map<Integer, Integer> produtoDasGarrafasDosDrinks(List<MovimentoVolume> livro,
                                                              Collection<MlDeIngrediente> drinks) {
        Set<Integer> idsDrink = new HashSet<>();
        drinks.forEach(d -> idsDrink.add(d.idDrink()));
        Map<Integer, Integer> produtoDaGarrafa = new HashMap<>();
        for (MovimentoVolume m : livro) {
            if (m.getIdUnidadeBebida() == null || !idsDrink.contains(m.getIdProdutoVendido())
                    || produtoDaGarrafa.containsKey(m.getIdUnidadeBebida())) {
                continue;
            }
            Integer idProduto = unidadeBebidaRepository.findIdProduto(m.getIdUnidadeBebida())
                    .orElseThrow(() -> new IllegalStateException("Garrafa da venda não encontrada: "
                            + m.getIdUnidadeBebida()));
            produtoDaGarrafa.put(m.getIdUnidadeBebida(), idProduto);
        }
        return produtoDaGarrafa;
    }

    /**
     * Quanto ml de cada garrafa volta ao ingrediente {@code idIngrediente} do drink {@code idDrink}. Considera
     * SÓ as linhas do livro em que o drink é o produto vendido e a garrafa é daquele ingrediente
     * ({@code produtoDaGarrafa}: garrafa → produto). Assim, dois drinks que usam o mesmo ingrediente na mesma
     * venda, ou dois ingredientes do mesmo drink, nunca se misturam. Consumido por garrafa = linhas VENDA; já
     * devolvido = linhas CANCELAMENTO; devolve primeiro para a garrafa consumida por último. Mais ml do que o
     * que sobra ⇒ {@link IllegalStateException}, como em {@link #alocarMl}.
     */
    static Map<Integer, Integer> alocarMlIngrediente(List<MovimentoVolume> livro, Integer idDrink,
                                                     Integer idIngrediente, Map<Integer, Integer> produtoDaGarrafa,
                                                     int mlADevolver) {
        Map<Integer, Integer> consumido = new LinkedHashMap<>();
        Map<Integer, Integer> devolvido = new HashMap<>();
        List<MovimentoVolume> ordem = new ArrayList<>(livro);
        ordem.sort(Comparator.comparing(MovimentoVolume::getId).reversed());
        for (MovimentoVolume m : ordem) {
            if (!idDrink.equals(m.getIdProdutoVendido())
                    || !idIngrediente.equals(produtoDaGarrafa.get(m.getIdUnidadeBebida()))) {
                continue;
            }
            if (m.getTipo() == TipoMovimentoVolume.VENDA) {
                consumido.merge(m.getIdUnidadeBebida(), Math.negateExact(m.getMlDelta()), Math::addExact);
            } else if (m.getTipo() == TipoMovimentoVolume.CANCELAMENTO) {
                devolvido.merge(m.getIdUnidadeBebida(), m.getMlDelta(), Math::addExact);
            }
        }
        int restante = mlADevolver;
        Map<Integer, Integer> alocacao = new TreeMap<>();
        for (Map.Entry<Integer, Integer> g : consumido.entrySet()) {
            if (restante <= 0) {
                break;
            }
            int disponivel = g.getValue() - devolvido.getOrDefault(g.getKey(), 0);
            int ml = Math.min(Math.max(disponivel, 0), restante);
            if (ml > 0) {
                alocacao.put(g.getKey(), ml);
                restante -= ml;
            }
        }
        if (restante > 0) {
            throw new IllegalStateException("ml devolvido passaria do consumido na venda (drink " + idDrink
                    + ", ingrediente " + idIngrediente + ").");
        }
        return alocacao;
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }
}
