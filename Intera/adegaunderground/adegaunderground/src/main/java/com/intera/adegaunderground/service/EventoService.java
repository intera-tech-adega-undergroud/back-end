package com.intera.adegaunderground.service;

import com.intera.adegaunderground.repository.EventoComboItemRepository;
import com.intera.adegaunderground.entity.EventoComboItem;
import com.intera.adegaunderground.dto.*;
import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.stream.Collectors;

@Service
public class EventoService {

    @Autowired
    private EventoRepository eventoRepository;

    @Autowired
    private FuncionarioRepository funcionarioRepository;

    @Autowired
    private ClienteRepository clienteRepository;

    @Autowired
    private ProdutoRepository produtoRepository;

    @Autowired
    private ItemEventoRepository itemEventoRepository;

    @Autowired
    private UnidadeBebidaRepository unidadeBebidaRepository;

    @Autowired
    private ComboRepository comboRepository;

    @Autowired
    private MovimentacaoEstoqueService movimentacaoEstoqueService;

    @PersistenceContext
    private EntityManager entityManager;

    private static final Logger logger = LoggerFactory.getLogger(EventoService.class);

    @Autowired
    private FormaPagamentoRepository formaPagamentoRepository;

    @Autowired
    private EventoPagamentoRepository eventoPagamentoRepository;

    @Autowired
    private CaixaService caixaService;

    @Autowired
    private PromocaoAplicador promocaoAplicador;

    @Autowired
    private EventoComboItemRepository eventoComboItemRepository;

    private final EstoqueNotifier estoqueNotifier;

    public EventoService(EstoqueNotifier estoqueNotifier) {
        this.estoqueNotifier = estoqueNotifier;
    }

    public VendaBigNumberDTO buscarVendasMes() {
        var resultadoQuery = eventoRepository.buscarVendasMes();

        if (resultadoQuery.isEmpty()) return null;

        Object[] resultado = resultadoQuery.get(0);

        if (resultado[0] == null || resultado[1] == null) return null;

        Double valorTotal = ((Number) resultado[0]).doubleValue();
        Long totalVendas = ((Number) resultado[1]).longValue();

        return new VendaBigNumberDTO(valorTotal, totalVendas);
    }

    public VendaBigNumberDTO buscarFaturamentoDia() {
        var resultadoQuery = eventoRepository.buscarFaturamentoDia();

        if (resultadoQuery.isEmpty()) return null;

        Object[] resultado = resultadoQuery.get(0);

        if (resultado[0] == null || resultado[1] == null) return null;

        Double valorTotal = ((Number) resultado[0]).doubleValue();
        Long totalVendas = ((Number) resultado[1]).longValue();

        return new VendaBigNumberDTO(valorTotal, totalVendas);
    }

    public List<RankFuncionarioDTO> buscarRankFuncionarios() {
        var resultadoQuery = eventoRepository.buscarRankFuncionarios();

        if (resultadoQuery.isEmpty()) return null;

        List<RankFuncionarioDTO> lista = new ArrayList<>();

        for (Object[] resultado : resultadoQuery) {
            Long idFuncionario = ((Number) resultado[0]).longValue();
            String vendedor = resultado[1].toString();
            Long quantidadeVendas = ((Number) resultado[2]).longValue();
            Double valorTotalVendido = ((Number) resultado[3]).doubleValue();

            lista.add(new RankFuncionarioDTO(
                    idFuncionario,
                    vendedor,
                    quantidadeVendas,
                    valorTotalVendido
            ));
        }

        return lista;
    }

    public List<GraficoDashDTO> buscarGraficoDash(
            LocalDate dataInicio,
            LocalDate dataFim
    ) {
        if (dataInicio == null || dataFim == null) {
            throw new IllegalArgumentException("As datas são obrigatórias");
        }

        if (dataInicio.isAfter(dataFim)) {
            throw new IllegalArgumentException("Data inicial não pode ser maior que data final");
        }

        var resultadoQuery = eventoRepository.buscarGraficoDash(dataInicio, dataFim);

        List<GraficoDashDTO> lista = new ArrayList<>();

        for (Object[] resultado : resultadoQuery) {

            Object valorData = resultado[0];

            LocalDate data;

            if (valorData instanceof LocalDate) {

                data = (LocalDate) valorData;

            } else if (valorData instanceof java.sql.Date) {

                data = ((java.sql.Date) valorData).toLocalDate();

            } else {

                throw new RuntimeException(
                        "Tipo inesperado: " +
                                valorData.getClass()
                );
            }

            Double valorTotalVendas =
                    ((Number) resultado[1]).doubleValue();

            lista.add(
                    new GraficoDashDTO(
                            data,
                            valorTotalVendas
                    )
            );
        }

        return lista;
    }

    public List<FiadoDTO> buscarTodosClientesFiado() {
        List<Cliente> clientes = clienteRepository.findAll();

        List<FiadoDTO> lista = new ArrayList<>();

        for (Cliente cliente : clientes) {

            Evento ultimoEvento =
                    eventoRepository.findFirstByCliente_IdClienteOrderByDataHoraEventoDesc(
                            cliente.getIdCliente()
                    );

            String dataVenda = ultimoEvento != null && ultimoEvento.getDataHoraEvento() != null
                    ? ultimoEvento.getDataHoraEvento().toLocalDate().format(
                    java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")
            )
                    : "-";

            BigDecimal saldoDevedor = cliente.getSaldoDevedor() != null ? cliente.getSaldoDevedor() : BigDecimal.ZERO;
            String status = saldoDevedor.signum() <= 0 ? "Pago" : "Em Aberto";

            lista.add(new FiadoDTO(
                    cliente.getIdCliente(),
                    cliente.getNome(),
                    saldoDevedor.doubleValue(),
                    dataVenda,
                    status,
                    new ArrayList<>()
            ));
        }

        return lista;
    }

    public List<FiadoDTO> buscarFiadosPorPeriodo(
            LocalDate dataInicio,
            LocalDate dataFim
    ) {
        if (dataInicio == null || dataFim == null || dataInicio.isAfter(dataFim)) {
            throw new IllegalArgumentException("Informe as duas datas, em ordem válida.");
        }
        return eventoRepository.buscarTodosClientesFiadoPorPeriodo(dataInicio, dataFim).stream()
                .map(row -> new FiadoDTO(
                        ((Number) row[0]).intValue(),
                        (String) row[1],
                        ((Number) row[2]).doubleValue(),
                        row[3] == null ? "-" : formatCreditDate(row[3]),
                        (String) row[4],
                        List.of()
                )).toList();
    }

    private String formatCreditDate(Object value) {
        LocalDateTime date = value instanceof java.sql.Timestamp timestamp
                ? timestamp.toLocalDateTime() : (LocalDateTime) value;
        return date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    public List<FiadoDTO> buscarTodosFiados() {
        return buscarTodosClientesFiado();
    }

    @Transactional
    public Evento salvarVenda(VendaDTO dto) {
        Map<Integer, Integer> quantities = aggregateItems(dto);

        // Quem opera vem do token (nunca do corpo); o responsável pode ser outro, só com permissão.
        Funcionario executor = usuarioLogado();
        Funcionario funcionario = resolverResponsavel(dto, executor);
        Caixa caixa = caixaService.exigirCaixaAberto(dto.idCaixa());

        Cliente cliente = null;
        if (dto.idCliente() != null) {
            cliente = clienteRepository.findById(dto.idCliente())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cliente não encontrado"));
            // Evita perder atualização do saldo devedor com duas vendas fiado simultâneas.
            entityManager.refresh(cliente, LockModeType.PESSIMISTIC_WRITE);
        }

        Map<Integer, Produto> produtos = new LinkedHashMap<>();
        for (Map.Entry<Integer, Integer> entry : quantities.entrySet()) {
            Produto produto = produtoRepository.findById(entry.getKey())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado"));
            validarProdutoVendido(produto);
            produtos.put(entry.getKey(), produto);
        }

        // Trava os produtos (ordem crescente de id) antes de ler preço e saldo.
        bloquearProdutos(produtos.values());

        // Precifica com o preço vigente agora; o valor fica gravado na venda (histórico imutável).
        // D-Q: a promoção é escolhida aqui, no servidor (nunca vem do front), uma por item; o subtotal é a soma dos
        // subtotais dos itens já promocionais e o desconto manual incide sobre ele.
        LocalDateTime agora = LocalDateTime.now();
        // Composição de cada DRINK, já conferida e em ordem crescente de id do ingrediente.
        Map<Integer, List<Combo>> composicoesDrink = new HashMap<>();
        for (Produto produto : produtos.values()) {
            validarProdutoVendido(produto);
            // D-N: lido depois da trava, antes de gravar qualquer coisa (nada é baixado se falhar).
            exigirProdutoAtivo(produto);
            if (ehDrink(produto)) {
                composicoesDrink.put(produto.getIdProduto(), composicaoDoDrink(produto));
            }
        }
        Map<Integer, PromocaoAplicador.PrecoItem> promocoes = promocaoAplicador.precos(produtos.values(), agora);
        Map<Integer, PromocaoAplicador.PrecoItem> precos = new HashMap<>();
        BigDecimal subtotal = BigDecimal.ZERO.setScale(2);
        for (Map.Entry<Integer, Integer> entry : quantities.entrySet()) {
            Produto produto = produtos.get(entry.getKey());
            PromocaoAplicador.PrecoItem preco = promocoes.getOrDefault(entry.getKey(),
                    PromocaoAplicador.PrecoItem.semPromocao(PromocaoAplicador.precoCheio(produto)));
            precos.put(entry.getKey(), preco);
            subtotal = subtotal.add(preco.precoUnitario().multiply(BigDecimal.valueOf(entry.getValue())));
        }
        subtotal = subtotal.setScale(2, RoundingMode.HALF_UP);

        Desconto desconto = calcularDesconto(dto, subtotal);
        if (desconto.valor().signum() > 0) {
            // Falha antes de gravar qualquer coisa; o autorizador é sempre o usuário logado.
            autorizadorDoDesconto();
        }
        BigDecimal total = subtotal.subtract(desconto.valor());
        // Total final (após promoções e desconto manual) precisa ser positivo; nada foi gravado até aqui.
        if (total.signum() <= 0) {
            throw new IllegalArgumentException("O total da venda deve ser maior que zero.");
        }
        List<ParcelaPagamento> parcelas = planejarPagamentos(dto, total);
        BigDecimal valorFiado = calcularValorFiado(dto, parcelas, total);
        boolean pago = valorFiado.signum() == 0;
        if (dto.pagamentos() != null && !dto.pagamentos().isEmpty() && dto.pago() != pago) {
            throw new IllegalArgumentException("O campo 'pago' não confere com as formas de pagamento informadas.");
        }
        if (valorFiado.signum() > 0 && cliente == null) {
            throw new IllegalArgumentException("Venda fiado precisa de um cliente.");
        }

        Evento evento = new Evento();
        evento.setTipo(TipoEvento.VENDA);
        evento.setFormaPagamento(descreverFormas(dto, parcelas));
        evento.setPago(pago);
        evento.setDataHoraEvento(agora);
        evento.setFuncionario(funcionario);
        evento.setExecutor(executor);
        evento.setCaixa(caixa);
        evento.setSubtotal(subtotal);
        evento.setDescontoTipo(desconto.tipo());
        evento.setDescontoPercentual(desconto.percentual());
        evento.setDescontoValor(desconto.valor());
        evento.setTotal(total);
        evento.setStatus(StatusVenda.CONCLUIDA);
        evento.setValoresEstimados(false);
        if (desconto.valor().signum() > 0) {
            evento.setFuncionarioDesconto(autorizadorDoDesconto());
        }

        if (cliente != null) {
            evento.setCliente(cliente);
            if (valorFiado.signum() > 0) {
                BigDecimal saldoAtual = cliente.getSaldoDevedor() != null ? cliente.getSaldoDevedor() : BigDecimal.ZERO;
                cliente.setSaldoDevedor(saldoAtual.add(valorFiado));
                clienteRepository.save(cliente);
            }
        }

        Evento eventoSalvo = eventoRepository.save(evento);

        ContextoVenda ctx = new ContextoVenda(eventoSalvo.getIdEvento(), executor.getIdFuncionario());

        for (ParcelaPagamento parcela : parcelas) {
            EventoPagamento pagamento = new EventoPagamento();
            pagamento.setEvento(eventoSalvo);
            pagamento.setFormaPagamento(parcela.forma());
            pagamento.setValorRecebido(parcela.recebido());
            pagamento.setValorAplicado(parcela.aplicado());
            pagamento.setTroco(parcela.troco());
            eventoPagamentoRepository.save(pagamento);
        }

        for (Map.Entry<Integer, Integer> entry : quantities.entrySet()) {

            Produto produto = produtos.get(entry.getKey());

            String categoria =
                    produto.getCategoria()
                            .getCategoria()
                            .toString();

            List<EventoComboItem> composicao = new ArrayList<>();
            List<Combo> itensCombo = List.of();
            if (categoria.equals("COMBO")) {

                itensCombo =
                        comboRepository.findByProdutoPai(produto);
                if (itensCombo.isEmpty()) {
                    throw new IllegalArgumentException("Combo sem componentes cadastrados: " + produto.getIdProduto());
                }

                for (Combo combo : itensCombo) {

                    Produto produtoCombo =
                            combo.getProdutoFilho();

                    Integer quantidadeFinal =
                            Math.multiplyExact(combo.getQuantidade(), entry.getValue());

                    processarBaixaEstoque(
                            produtoCombo,
                            quantidadeFinal,
                            ctx
                    );
                    // Item 15: fotografia da composição vendida (a devolução usa esta, não o cadastro atual).
                    composicao.add(new EventoComboItem(eventoSalvo.getIdEvento(), produto.getIdProduto(),
                            produtoCombo.getIdProduto(), combo.getQuantidade(), quantidadeFinal));
                }

            } else if (categoria.equals("DRINK")) {

                // O drink não tem saldo próprio: baixa cada ingrediente pela composição (ordem crescente de id).
                itensCombo = composicoesDrink.get(produto.getIdProduto());
                composicao.addAll(baixarComposicaoDoDrink(eventoSalvo.getIdEvento(), produto, itensCombo,
                        entry.getValue(), ctx));

            } else {

                processarBaixaEstoque(
                        produto,
                        entry.getValue(),
                        ctx
                );
            }

            ItemEvento item = new ItemEvento();

            item.setEvento(eventoSalvo);

            item.setProduto(produto);

            item.setQuantidade(
                    entry.getValue()
            );
            PromocaoAplicador.PrecoItem preco = precos.get(entry.getKey());
            BigDecimal quantidade = BigDecimal.valueOf(entry.getValue());
            item.setPrecoCheio(preco.precoCheio());
            item.setPrecoUnitario(preco.precoUnitario());
            item.setSubtotalItem(preco.precoUnitario().multiply(quantidade).setScale(2, RoundingMode.HALF_UP));
            item.setDescontoPromocao(preco.descontoPorUnidade().multiply(quantidade).setScale(2, RoundingMode.HALF_UP));
            item.setPromocao(preco.promocao());
            // Fotografia do custo (020): lida agora, com o produto travado; nunca recalculada depois.
            item.setCustoUnitario(CustoItemVenda.custoUnitario(produto, itensCombo));

            if (composicao.isEmpty()) {
                itemEventoRepository.save(item);
            } else {
                // O item do combo/drink vai ao banco antes da composição (FK de evento_combo_item para item_evento).
                itemEventoRepository.saveAndFlush(item);
                eventoComboItemRepository.saveAll(composicao);
            }
        }

        return eventoSalvo;
    }

    // O desconto exige a permissão e é atribuído a quem está logado; o id enviado pelo cliente é ignorado.
    private Funcionario autorizadorDoDesconto() {
        if (!UsuarioLogado.temPermissao(PermissaoCodigo.VENDAS_DESCONTO)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para conceder desconto");
        }
        return usuarioLogado();
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }

    private Funcionario resolverResponsavel(VendaDTO dto, Funcionario executor) {
        Integer id = dto.idFuncionario();
        if (id == null || id.equals(executor.getIdFuncionario())) {
            return executor;
        }
        if (!UsuarioLogado.temPermissao(PermissaoCodigo.VENDAS_ATRIBUIR)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Você não tem permissão para registrar a venda em nome de outro funcionário");
        }
        Funcionario responsavel = funcionarioRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Funcionário não encontrado"));
        if (Boolean.FALSE.equals(responsavel.getAtivo())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O responsável escolhido está desativado");
        }
        return responsavel;
    }

    private record Desconto(DescontoTipo tipo, BigDecimal percentual, BigDecimal valor) {
    }

    private record ParcelaPagamento(FormaPagamento forma, BigDecimal recebido, BigDecimal aplicado, BigDecimal troco) {
    }

    private Desconto calcularDesconto(VendaDTO dto, BigDecimal subtotal) {
        if (dto.descontoTipo() == null) {
            if (dto.descontoValor() != null && dto.descontoValor().signum() > 0) {
                throw new IllegalArgumentException("Informe o tipo do desconto (VALOR ou PERCENTUAL).");
            }
            return new Desconto(null, null, BigDecimal.ZERO.setScale(2));
        }
        if (dto.descontoValor() == null) {
            throw new IllegalArgumentException("Informe o valor do desconto.");
        }
        if (dto.descontoTipo() == DescontoTipo.PERCENTUAL) {
            if (dto.descontoValor().compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException("Desconto percentual não pode passar de 100%.");
            }
            BigDecimal percentual = dto.descontoValor().setScale(2, RoundingMode.HALF_UP);
            BigDecimal valor = subtotal.multiply(percentual)
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            return new Desconto(DescontoTipo.PERCENTUAL, percentual, valor);
        }
        BigDecimal valor = dto.descontoValor().setScale(2, RoundingMode.HALF_UP);
        if (valor.compareTo(subtotal) > 0) {
            throw new IllegalArgumentException("Desconto não pode ser maior que o subtotal da venda.");
        }
        return new Desconto(DescontoTipo.VALOR, null, valor);
    }

    private List<ParcelaPagamento> planejarPagamentos(VendaDTO dto, BigDecimal total) {
        List<ParcelaPagamento> parcelas = new ArrayList<>();
        if (dto.pagamentos() == null || dto.pagamentos().isEmpty()) {
            // Formato antigo: uma única forma, valor integral. Se a forma não for reconhecida, não grava parcela.
            String codigo = dto.pago() ? codigoDaFormaLegada(dto.formaPagamento()) : "FIADO";
            if (codigo != null) {
                formaPagamentoRepository.findByCodigoAndAtivoTrue(codigo)
                        .ifPresent(f -> parcelas.add(new ParcelaPagamento(f, total, total, BigDecimal.ZERO.setScale(2))));
            }
            return parcelas;
        }
        // Formas que não são dinheiro valem exatamente o valor informado; o dinheiro recebe o que sobrar
        // (é ele que pode gerar troco), por isso é processado depois, independente da ordem enviada.
        List<FormaPagamento> formas = new ArrayList<>();
        for (PagamentoDTO p : dto.pagamentos()) {
            String codigo = p.forma().trim().toUpperCase(Locale.ROOT);
            formas.add(formaPagamentoRepository.findByCodigoAndAtivoTrue(codigo)
                    .orElseThrow(() -> new IllegalArgumentException("Forma de pagamento inválida: " + codigo)));
        }
        ParcelaPagamento[] resultado = new ParcelaPagamento[formas.size()];
        BigDecimal restante = total;
        for (int i = 0; i < formas.size(); i++) {
            if (Boolean.TRUE.equals(formas.get(i).getEhDinheiro())) {
                continue;
            }
            BigDecimal recebido = dto.pagamentos().get(i).valorRecebido().setScale(2, RoundingMode.HALF_UP);
            if (recebido.compareTo(restante) > 0) {
                throw new IllegalArgumentException("Valor de " + formas.get(i).getCodigo() + " maior que o restante da venda.");
            }
            resultado[i] = new ParcelaPagamento(formas.get(i), recebido, recebido, BigDecimal.ZERO.setScale(2));
            restante = restante.subtract(recebido);
        }
        for (int i = 0; i < formas.size(); i++) {
            if (resultado[i] != null) {
                continue;
            }
            BigDecimal recebido = dto.pagamentos().get(i).valorRecebido().setScale(2, RoundingMode.HALF_UP);
            BigDecimal aplicado = recebido.min(restante);
            resultado[i] = new ParcelaPagamento(formas.get(i), recebido, aplicado, recebido.subtract(aplicado));
            restante = restante.subtract(aplicado);
        }
        parcelas.addAll(List.of(resultado));
        if (restante.signum() != 0) {
            throw new IllegalArgumentException("Os pagamentos não cobrem o total da venda. Falta: " + restante);
        }
        return parcelas;
    }

    private BigDecimal calcularValorFiado(VendaDTO dto, List<ParcelaPagamento> parcelas, BigDecimal total) {
        if (dto.pagamentos() == null || dto.pagamentos().isEmpty()) {
            return dto.pago() ? BigDecimal.ZERO : total;
        }
        return parcelas.stream()
                .filter(p -> Boolean.TRUE.equals(p.forma().getGeraSaldoDevedor()))
                .map(ParcelaPagamento::aplicado)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private String descreverFormas(VendaDTO dto, List<ParcelaPagamento> parcelas) {
        if (dto.pagamentos() == null || dto.pagamentos().isEmpty()) {
            return dto.formaPagamento();
        }
        String texto = parcelas.stream().map(p -> p.forma().getCodigo()).collect(Collectors.joining("+"));
        return texto.length() > 45 ? texto.substring(0, 45) : texto;
    }

    /** Código da forma a partir do texto antigo ("Dinheiro", "Cartão de Crédito"...); null se não reconhecer. */
    static String codigoDaFormaLegada(String forma) {
        if (forma == null) {
            return null;
        }
        String n = Normalizer.normalize(forma, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT);
        if (n.contains("DINHEIRO")) return "DINHEIRO";
        if (n.contains("PIX")) return "PIX";
        if (n.contains("DEBIT")) return "DEBITO";
        if (n.contains("CREDIT")) return "CREDITO";
        if (n.contains("FIADO")) return "FIADO";
        return null;
    }

    private Map<Integer, Integer> aggregateItems(VendaDTO dto) {
        if (dto.pago() == null
                || dto.formaPagamento() == null || dto.formaPagamento().isBlank()
                || dto.itens() == null || dto.itens().isEmpty()) {
            throw new IllegalArgumentException("Informe pagamento e pelo menos um item de venda.");
        }
        if (!dto.pago() && dto.idCliente() == null) {
            throw new IllegalArgumentException("Venda fiado precisa de um cliente.");
        }
        Map<Integer, Integer> quantities = new LinkedHashMap<>();
        for (ItemVendaDTO item : dto.itens()) {
            if (item == null || item.idProduto() == null || item.quantidade() == null || item.quantidade() <= 0) {
                throw new IllegalArgumentException("Cada item precisa de produto e quantidade maior que zero.");
            }
            quantities.merge(item.idProduto(), item.quantidade(), Math::addExact);
        }
        return quantities;
    }

    private void validateStockProduct(Produto produto) {
        if (produto == null || produto.getCategoria() == null || produto.getCategoria().getCategoria() == null) {
            throw new IllegalArgumentException("Produto sem categoria cadastrada.");
        }
        if (produto.getPreco() == null || produto.getQtdUnidade() == null || produto.getQtdMinimo() == null) {
            throw new IllegalArgumentException("Produto com preço ou dados de estoque incompletos: " + produto.getIdProduto());
        }
    }

    /**
     * Dados mínimos do produto vendido. O DRINK não tem saldo nem mínimo próprios (baixa os ingredientes), então
     * só precisa de categoria e preço; os demais seguem {@link #validateStockProduct}.
     */
    private void validarProdutoVendido(Produto produto) {
        if (produto == null || produto.getCategoria() == null || produto.getCategoria().getCategoria() == null) {
            throw new IllegalArgumentException("Produto sem categoria cadastrada.");
        }
        if (!ehDrink(produto)) {
            validateStockProduct(produto);
            return;
        }
        if (produto.getPreco() == null) {
            throw new IllegalArgumentException("Produto com preço ou dados de estoque incompletos: " + produto.getIdProduto());
        }
    }

    private static boolean ehDrink(Produto produto) {
        return produto.getCategoria() != null && produto.getCategoria().getCategoria() == CategoriaBebida.DRINK;
    }

    /**
     * D-N: produto excluído (ativo=false) não é vendido (400). No combo, cada componente também precisa estar
     * ativo; no drink, cada ingrediente. ativo nulo conta como ativo (a coluna tem DEFAULT 1).
     */
    private void exigirProdutoAtivo(Produto produto) {
        if (Boolean.FALSE.equals(produto.getAtivo())) {
            throw new IllegalArgumentException("Produto excluído: " + descrever(produto)
                    + " não pode ser vendido. Reative-o no cadastro para vender.");
        }
        if (produto.getCategoria().getCategoria() == CategoriaBebida.COMBO) {
            for (Combo combo : comboRepository.findByProdutoPai(produto)) {
                Produto componente = combo.getProdutoFilho();
                if (componente != null && Boolean.FALSE.equals(componente.getAtivo())) {
                    throw new IllegalArgumentException("Produto excluído no combo " + descrever(produto)
                            + ": o componente " + descrever(componente)
                            + " foi excluído. Reative o componente ou ajuste o combo antes de vender.");
                }
            }
        } else if (ehDrink(produto)) {
            for (Combo linha : comboRepository.findByProdutoPai(produto)) {
                Produto ingrediente = linha.getProdutoFilho();
                if (ingrediente != null && Boolean.FALSE.equals(ingrediente.getAtivo())) {
                    throw new IllegalArgumentException("Produto excluído no drink " + descrever(produto)
                            + ": o ingrediente " + descrever(ingrediente)
                            + " foi excluído. Reative o ingrediente ou ajuste o drink antes de vender.");
                }
            }
        }
    }

    /**
     * Composição do DRINK conferida antes de gravar qualquer coisa, em ordem crescente de id do ingrediente
     * (mesma ordem em todas as vendas, contra deadlock). Vazia ⇒ 400. Linha em ml precisa de garrafa com volume.
     */
    private List<Combo> composicaoDoDrink(Produto drink) {
        List<Combo> linhas = new ArrayList<>(comboRepository.findByProdutoPai(drink));
        if (linhas.isEmpty()) {
            throw new IllegalArgumentException("Drink sem composição cadastrada: " + descrever(drink)
                    + ". Cadastre os ingredientes antes de vender.");
        }
        linhas.sort(java.util.Comparator.comparing((Combo c) -> c.getProdutoFilho().getIdProduto()));
        for (Combo linha : linhas) {
            Produto ingrediente = linha.getProdutoFilho();
            if (ingrediente.getCategoria() != null && ingrediente.getCategoria().getCategoria() == CategoriaBebida.DRINK) {
                throw new IllegalArgumentException("O drink " + descrever(drink) + " tem outro drink como ingrediente: "
                        + descrever(ingrediente) + ". Ajuste a composição antes de vender.");
            }
            validateStockProduct(ingrediente);
            if (linha.getQuantidadeMl() != null) {
                if (linha.getQuantidadeMl() <= 0
                        || ingrediente.getVolumeMl() == null || ingrediente.getVolumeMl() <= 0) {
                    throw new IllegalArgumentException("Ingrediente em ml do drink " + descrever(drink)
                            + " precisa de ml e de garrafa com volume maiores que zero: " + descrever(ingrediente) + ".");
                }
            } else if (linha.getQuantidade() == null || linha.getQuantidade() <= 0) {
                throw new IllegalArgumentException("Ingrediente do drink " + descrever(drink)
                        + " sem quantidade: " + descrever(ingrediente) + ".");
            }
        }
        return linhas;
    }

    /**
     * Baixa os ingredientes de {@code drinks} DRINKs vendidos e devolve a fotografia da composição
     * (evento_combo_item). Linha em ml: consome quantidadeMl × drinks da garrafa do ingrediente, com o drink
     * como produto vendido no livro de volume; snapshot com quantidadePorCombo = 1 e quantidadeTotal = drinks.
     * Linha em unidades: baixa quantidade × drinks pelo caminho normal do componente.
     */
    private List<EventoComboItem> baixarComposicaoDoDrink(Integer idEvento, Produto drink, List<Combo> linhas,
                                                          int drinks, ContextoVenda ctx) {
        List<EventoComboItem> fotografia = new ArrayList<>();
        for (Combo linha : linhas) {
            Produto ingrediente = linha.getProdutoFilho();
            if (linha.getQuantidadeMl() != null) {
                int mlTotal = Math.multiplyExact(linha.getQuantidadeMl(), drinks);
                consumirMl(ingrediente, mlTotal, drink.getIdProduto(), ctx);
                fotografia.add(new EventoComboItem(idEvento, drink.getIdProduto(), ingrediente.getIdProduto(),
                        1, drinks, linha.getQuantidadeMl()));
            } else {
                int quantidade = Math.multiplyExact(linha.getQuantidade(), drinks);
                processarBaixaEstoque(ingrediente, quantidade, ctx);
                fotografia.add(new EventoComboItem(idEvento, drink.getIdProduto(), ingrediente.getIdProduto(),
                        linha.getQuantidade(), quantidade));
            }
        }
        return fotografia;
    }

    private static String descrever(Produto produto) {
        return "\"" + produto.getNome() + "\" (id " + produto.getIdProduto() + ")";
    }

    /** Dados da venda em andamento, usados só para rastrear as movimentações nos livros. */
    private record ContextoVenda(Integer idEvento, Integer idFuncionario) {
    }

    private void consumirMlUnidadeBebida(
            Produto produtoDose,
            Produto produtoControle,
            Integer quantidadeDosesVendidas,
            ContextoVenda ctx
    ) {
        if (produtoDose.getVolumeMl() == null || produtoDose.getVolumeMl() <= 0
                || produtoControle.getVolumeMl() == null || produtoControle.getVolumeMl() <= 0) {
            throw new IllegalArgumentException("Produto fracionado precisa de volume maior que zero.");
        }
        int mlTotal = Math.multiplyExact(produtoDose.getVolumeMl(), quantidadeDosesVendidas);
        logger.debug("venda_fracionada produto={} controle={} doses={} ml={}",
                produtoDose.getIdProduto(), produtoControle.getIdProduto(), quantidadeDosesVendidas, mlTotal);
        consumirMl(produtoControle, mlTotal, produtoDose.getIdProduto(), ctx);
    }

    /**
     * Consome {@code mlTotal} das garrafas de {@code produtoControle}: a aberta mais antiga primeiro; acabando,
     * abre a próxima lacrada (ou uma virtual). Cada consumo vai ao livro de volume como VENDA, com
     * {@code idProdutoVendido} (a dose ou o drink vendido).
     */
    private void consumirMl(Produto produtoControle, int mlTotal, Integer idProdutoVendido, ContextoVenda ctx) {
        int mlRestante = mlTotal;
        while (mlRestante > 0) {
            // Leitura com trava (FOR UPDATE): outra venda simultânea espera esta terminar.
            UnidadeBebida unidade = unidadeBebidaRepository
                    .findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(
                            produtoControle.getIdProduto(), StatusBebida.ABERTO)
                    .orElse(null);

            if (unidade == null) {
                unidade = abrirGarrafa(produtoControle, ctx);
            }

            int mlAntes = unidade.getMlAtual() == null ? 0 : unidade.getMlAtual();
            int consumido = Math.min(mlAntes, mlRestante);
            unidade.setMlAtual(mlAntes - consumido);
            mlRestante -= consumido;

            if (consumido > 0) {
                movimentacaoEstoqueService.registrarVolume(unidade, TipoMovimentoVolume.VENDA, -consumido,
                        mlAntes, idProdutoVendido, ctx.idEvento(), ctx.idFuncionario());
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
     * Abre uma garrafa para a venda: usa uma lacrada do estoque ou, se não houver, cria uma unidade
     * "virtual" (estoque negativo é permitido, a venda nunca é bloqueada por saldo).
     */
    private UnidadeBebida abrirGarrafa(Produto produtoControle, ContextoVenda ctx) {
        UnidadeBebida unidade = unidadeBebidaRepository
                .findFirstByProduto_IdProdutoAndStatusAndMlAtualGreaterThanOrderByIdUnidadeBebidaAsc(
                        produtoControle.getIdProduto(), StatusBebida.FECHADO, 0)
                .orElse(null);

        if (unidade == null) {
            logger.warn("garrafa_virtual_criada produto={} evento={}", produtoControle.getIdProduto(), ctx.idEvento());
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
                -1, saldoAnterior, ctx.idEvento(), ctx.idFuncionario());
        movimentacaoEstoqueService.registrarVolume(unidade, TipoMovimentoVolume.ABERTURA, 0,
                unidade.getMlAtual(), null, ctx.idEvento(), ctx.idFuncionario());
        verificarEstoque(produtoControle);
        return unidade;
    }

    private Produto obterProdutoControleEstoque(
            Produto produto
    ) {

        if (produto.getProdutoPai() != null) {
            return produto.getProdutoPai();
        }

        return produto;
    }

    private void processarBaixaEstoque(
            Produto produto,
            Integer quantidade,
            ContextoVenda ctx
    ) {
        validateStockProduct(produto);

        String categoria =
                produto.getCategoria()
                        .getCategoria()
                        .toString();

        if (categoria.equals("DRINK")) {
            // Drink só é vendido pela própria composição (salvarVenda); não é componente de combo nem de drink.
            throw new IllegalArgumentException("Drink não pode ser baixado como componente: " + descrever(produto)
                    + ". Ajuste a composição antes de vender.");
        }

        boolean exigeFracionamento =
                categoria.equals("BEBIDA_FRACIONADA");

        if (!exigeFracionamento) {
            int saldoAnterior = produto.getQtdUnidade();
            produto.setQtdUnidade(Math.subtractExact(saldoAnterior, quantidade));
            produtoRepository.save(produto);
            movimentacaoEstoqueService.registrarEstoque(produto, TipoMovimentoEstoque.VENDA,
                    Math.negateExact(quantidade), saldoAnterior, ctx.idEvento(), ctx.idFuncionario());
            verificarEstoque(produto);
            return;
        }

        Produto produtoControle =
                obterProdutoControleEstoque(produto);
        validateStockProduct(produtoControle);

        consumirMlUnidadeBebida(
                produto,
                produtoControle,
                quantidade,
                ctx
        );
    }

    /**
     * Trava (SELECT ... FOR UPDATE) todos os produtos que a venda vai mexer, sempre em ordem crescente de
     * id para evitar deadlock entre vendas simultâneas. O refresh garante que o saldo lido é o último
     * confirmado, mesmo que outra venda tenha terminado enquanto esta esperava.
     */
    private void bloquearProdutos(java.util.Collection<Produto> produtosDaVenda) {
        Map<Integer, Produto> alvo = new java.util.TreeMap<>();
        for (Produto p : produtosDaVenda) {
            alvo.put(p.getIdProduto(), p);
            if (p.getCategoria().getCategoria().toString().equals("COMBO")) {
                for (Combo c : comboRepository.findByProdutoPai(p)) {
                    incluirComControle(alvo, c.getProdutoFilho());
                }
            } else if (ehDrink(p)) {
                // O drink não tem saldo próprio (nem usa mais o produtoPai): travam-se ele e os ingredientes.
                for (Combo c : comboRepository.findByProdutoPai(p)) {
                    incluirComControle(alvo, c.getProdutoFilho());
                }
            } else {
                incluirComControle(alvo, p);
            }
        }
        for (Produto p : alvo.values()) {
            entityManager.refresh(p, LockModeType.PESSIMISTIC_WRITE);
        }
    }

    private void incluirComControle(Map<Integer, Produto> alvo, Produto produto) {
        alvo.put(produto.getIdProduto(), produto);
        Produto controle = obterProdutoControleEstoque(produto);
        alvo.put(controle.getIdProduto(), controle);
    }

    private void verificarEstoque(
            Produto produto
    ) {

        if (
                produto.getQtdUnidade()
                        <=
                        produto.getQtdMinimo()
        ) {

            estoqueNotifier.notificarObservers(
                    produto
            );
        }
    }
}