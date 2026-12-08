package com.intera.adegaunderground.service;

import com.intera.adegaunderground.cache.DashboardCache;
import com.intera.adegaunderground.cache.DashboardCacheKeys;
import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.EscopoDashboardDTO;
import com.intera.adegaunderground.dto.MaisVendidosDashboardDTO;
import com.intera.adegaunderground.dto.ProdutoMaisVendidoDTO;
import com.intera.adegaunderground.dto.RankingVendedoresDashboardDTO;
import com.intera.adegaunderground.dto.VendedorRankingDTO;
import com.intera.adegaunderground.dto.PontoSerieDashboardDTO;
import com.intera.adegaunderground.dto.ReposicaoProdutoDTO;
import com.intera.adegaunderground.dto.ResumoVendasDashboardDTO;
import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.GravidadeEstoque;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.DashboardQueryRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Dashboard (item 12): resumo de vendas por período e escopo, e produtos que precisam de reposição.
 * Os endpoints antigos (vendas-mes, faturamento-dia, ranking-funcionarios, grafico-dashboard) não mudam.
 */
@Service
@Transactional(readOnly = true)
public class DashboardService {

    /** As mesmas categorias do alerta de estoque em tempo real (EstoqueObserverMensageria). */
    static final Set<CategoriaBebida> CATEGORIAS_REPOSICAO = Set.of(CategoriaBebida.BEBIDA_UNIDADE, CategoriaBebida.DIVERSOS);

    private final DashboardQueryRepository queries;
    private final CaixaRepository caixaRepository;
    private final FuncionarioRepository funcionarioRepository;
    private final Clock clock;
    private final DashboardCache cache;

    @Autowired
    public DashboardService(DashboardQueryRepository queries, CaixaRepository caixaRepository,
                            FuncionarioRepository funcionarioRepository, DashboardCache cache) {
        this(queries, caixaRepository, funcionarioRepository, Clock.systemDefaultZone(), cache);
    }

    /** Sem cache (sempre consulta o banco). */
    DashboardService(DashboardQueryRepository queries, CaixaRepository caixaRepository,
                     FuncionarioRepository funcionarioRepository, Clock clock) {
        this(queries, caixaRepository, funcionarioRepository, clock, DashboardCache.DESLIGADO);
    }

    DashboardService(DashboardQueryRepository queries, CaixaRepository caixaRepository,
                     FuncionarioRepository funcionarioRepository, Clock clock, DashboardCache cache) {
        this.queries = queries;
        this.caixaRepository = caixaRepository;
        this.funcionarioRepository = funcionarioRepository;
        this.clock = clock;
        this.cache = cache;
    }

    /**
     * Resumo de vendas. Período: datas do calendário com as duas pontas incluídas; sem as duas datas, o dia de
     * hoje. Escopo explícito: LOJA (padrão, sem idCaixa) ou CAIXA (com idCaixa); a resposta devolve o aplicado.
     * No escopo CAIXA vale a regra de posse do caixa: sem caixa_abrir_fechar, só os próprios caixas (403).
     * Cache: só depois das validações e da posse, com o período e o escopo já resolvidos na chave.
     */
    public ResumoVendasDashboardDTO resumoVendas(LocalDate dataInicio, LocalDate dataFim, String escopo, Integer idCaixa) {
        Periodo periodo = periodo(dataInicio, dataFim);
        LocalDate inicio = periodo.inicio();
        LocalDate fim = periodo.fim();
        EscopoDashboardDTO aplicado = escopo(escopo, idCaixa);
        return cache.obterOuCalcular(DashboardCache.RESUMO, DashboardCacheKeys.resumo(inicio, fim, aplicado),
                ResumoVendasDashboardDTO.class, () -> calcularResumo(inicio, fim, aplicado));
    }

    private ResumoVendasDashboardDTO calcularResumo(LocalDate inicio, LocalDate fim, EscopoDashboardDTO aplicado) {
        LocalDateTime start = inicio.atStartOfDay();
        LocalDateTime end = fim.plusDays(1).atStartOfDay();
        Integer caixa = aplicado.idCaixa();

        Object[] vendas = queries.vendas(start, end, caixa);
        long quantidadeVendas = ((Number) vendas[0]).longValue();
        BigDecimal bruto = valor(vendas[1]);
        BigDecimal devolucoes = valor(queries.devolucoes(start, end, caixa));

        List<TotalFormaPagamentoDTO> todas = queries.formasPagamento(start, end, caixa);
        List<TotalFormaPagamentoDTO> formas = todas.stream()
                .filter(f -> !Boolean.TRUE.equals(f.geraSaldoDevedor()))
                .toList();
        BigDecimal fiado = todas.stream()
                .filter(f -> Boolean.TRUE.equals(f.geraSaldoDevedor()))
                .map(f -> valor(f.valorAplicado()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        boolean porHora = inicio.equals(fim);
        BigDecimal liquido = bruto.subtract(devolucoes);
        long itens = queries.itens(start, end, caixa);
        Object[] devolvidoRow = queries.custoDevolvido(start, end, caixa);
        LucroBrutoEstimado.Movimento vendido = movimento(queries.custoVendido(start, end, caixa));
        LucroBrutoEstimado.Movimento devolvido = movimento(devolvidoRow);
        long unidadesDevolvidas = devolvidoRow == null || devolvidoRow.length < 6 || devolvidoRow[5] == null
                ? 0 : ((Number) devolvidoRow[5]).longValue();
        LucroBrutoEstimado.Resultado lucro = LucroBrutoEstimado.calcular(liquido, vendido, devolvido);
        return new ResumoVendasDashboardDTO(aplicado, inicio, fim, bruto, devolucoes, liquido,
                quantidadeVendas, itens, queries.canceladas(start, end, caixa),
                formas, fiado, valor(queries.semDivisaoRegistrada(start, end, caixa)),
                porHora ? ResumoVendasDashboardDTO.HORA : ResumoVendasDashboardDTO.DIA,
                serie(inicio, fim, porHora, queries.serieVendas(start, end, caixa, porHora),
                        queries.serieDevolucoes(start, end, caixa, porHora)),
                itens - unidadesDevolvidas, lucro.coberturaCusto(), lucro.lucroBrutoEstimado());
    }

    /** [valor, valor com custo, custo, itens sem custo, linhas, ...] → Movimento (linha ausente = vazio). */
    private static LucroBrutoEstimado.Movimento movimento(Object[] row) {
        if (row == null || row.length < 5) {
            return LucroBrutoEstimado.Movimento.VAZIO;
        }
        return new LucroBrutoEstimado.Movimento(decimal(row[0]), decimal(row[1]), decimal(row[2]),
                row[3] == null ? 0 : ((Number) row[3]).longValue(), row[4] == null ? 0 : ((Number) row[4]).longValue());
    }

    /** SUM com CASE pode vir como BigDecimal, inteiro ou double conforme o dialeto; null = 0. */
    private static BigDecimal decimal(Object v) {
        if (v == null) {
            return BigDecimal.ZERO;
        }
        return v instanceof BigDecimal b ? b : new BigDecimal(v.toString());
    }

    public static final int LIMITE_MAIS_VENDIDOS_PADRAO = 10;
    public static final int LIMITE_MAIS_VENDIDOS_MAXIMO = 50;

    /**
     * Produtos mais vendidos (item 12, desejável), LÍQUIDOS de devoluções parciais. Mesmo período, escopo e regra de
     * posse do resumo; só vendas CONCLUIDAS (canceladas ficam fora). Quantidade = soma de item_evento.quantidade
     * menos devolucao_item.quantidade do produto; valor = soma dos subtotais dos itens menos devolucao_item.valor.
     * As devoluções seguem a convenção do resumo: pela data e pelo caixa DA DEVOLUÇÃO (uma devolução de hoje de
     * uma venda de ontem desconta no ranking de hoje). Produto com quantidade líquida &lt;= 0 sai do ranking.
     * Combo conta como o próprio item (sem expandir os componentes); DRINK e BEBIDA_FRACIONADA contam em doses.
     * Ordem: quantidade, valor (decrescentes), nome (sem caixa), id. Limite padrão 10, de 1 a 50 (400 fora disso),
     * aplicado depois do desconto.
     */
    public MaisVendidosDashboardDTO maisVendidos(LocalDate dataInicio, LocalDate dataFim, String escopo,
                                                 Integer idCaixa, Integer limite) {
        int aplicadoLimite = limite == null ? LIMITE_MAIS_VENDIDOS_PADRAO : limite;
        if (aplicadoLimite < 1 || aplicadoLimite > LIMITE_MAIS_VENDIDOS_MAXIMO) {
            throw new IllegalArgumentException("O limite deve estar entre 1 e " + LIMITE_MAIS_VENDIDOS_MAXIMO + ".");
        }
        Periodo periodo = periodo(dataInicio, dataFim);
        EscopoDashboardDTO aplicado = escopo(escopo, idCaixa);
        return cache.obterOuCalcular(DashboardCache.MAIS_VENDIDOS,
                DashboardCacheKeys.maisVendidos(periodo.inicio(), periodo.fim(), aplicado, aplicadoLimite),
                MaisVendidosDashboardDTO.class, () -> calcularMaisVendidos(periodo, aplicado, aplicadoLimite));
    }

    private MaisVendidosDashboardDTO calcularMaisVendidos(Periodo periodo, EscopoDashboardDTO aplicado,
                                                          int aplicadoLimite) {
        LocalDateTime start = periodo.inicio().atStartOfDay();
        LocalDateTime end = periodo.fim().plusDays(1).atStartOfDay();
        Map<Integer, Object[]> devolvidos = new HashMap<>();
        for (Object[] d : queries.devolvidosPorProduto(start, end, aplicado.idCaixa())) {
            devolvidos.put((Integer) d[0], d);
        }
        List<ProdutoMaisVendidoDTO> produtos = queries.maisVendidos(start, end, aplicado.idCaixa()).stream()
                .map(r -> paraMaisVendido(r, devolvidos.get((Integer) r[0])))
                .filter(p -> p.quantidade() > 0)
                .sorted(ORDEM_MAIS_VENDIDOS)
                .limit(aplicadoLimite)
                .toList();
        return new MaisVendidosDashboardDTO(aplicado, periodo.inicio(), periodo.fim(), aplicadoLimite, produtos);
    }

    /** Mesma ordem de TOP_PRODUCTS_JPQL: quantidade, valor (decrescentes), nome sem caixa, id. */
    private static final Comparator<ProdutoMaisVendidoDTO> ORDEM_MAIS_VENDIDOS =
            Comparator.comparingLong(ProdutoMaisVendidoDTO::quantidade).reversed()
                    .thenComparing(ProdutoMaisVendidoDTO::valor, Comparator.reverseOrder())
                    .thenComparing(p -> p.nome() == null ? "" : p.nome().toLowerCase(Locale.ROOT))
                    .thenComparing(ProdutoMaisVendidoDTO::idProduto, Comparator.nullsLast(Comparator.naturalOrder()));

    /** Linha bruta de TOP_PRODUCTS_JPQL menos a linha de devoluções do mesmo produto (pode ser nula). */
    private static ProdutoMaisVendidoDTO paraMaisVendido(Object[] r, Object[] devolvido) {
        long quantidade = r[3] == null ? 0 : ((Number) r[3]).longValue();
        BigDecimal valor = valor(r[4]);
        if (devolvido != null) {
            quantidade -= devolvido[1] == null ? 0 : ((Number) devolvido[1]).longValue();
            valor = valor.subtract(valor(devolvido[2]));
        }
        return new ProdutoMaisVendidoDTO((Integer) r[0], (String) r[1],
                r[2] == null ? null : ((CategoriaBebida) r[2]).name(), quantidade, valor);
    }

    public static final int LIMITE_RANKING_PADRAO = 10;
    public static final int LIMITE_RANKING_MAXIMO = 50;

    /**
     * Ranking por vendedor (item 12, desejável). Só escopo LOJA: escopo CAIXA ou idCaixa dão 400 (no caixa há um
     * responsável só). Mesmo período e validação do resumo; só vendas CONCLUIDAS, atribuídas ao funcionário da venda.
     * Devoluções pela data da devolução (como no resumo), atribuídas ao vendedor da venda devolvida; por isso um
     * vendedor pode aparecer com 0 vendas e devolução no período. Ordem: FATURAMENTO (líquido, padrão) ou
     * QUANTIDADE (de vendas), desempate pela outra métrica, nome e id. Funcionário desativado continua (ativo=false).
     */
    public RankingVendedoresDashboardDTO rankingVendedores(LocalDate dataInicio, LocalDate dataFim, String escopo,
                                                           Integer idCaixa, Integer limite, String ordem) {
        String tipo = escopo == null || escopo.isBlank() ? EscopoDashboardDTO.LOJA : escopo.trim().toUpperCase(Locale.ROOT);
        if (!EscopoDashboardDTO.LOJA.equals(tipo) || idCaixa != null) {
            throw new IllegalArgumentException("O ranking por vendedor só existe no escopo LOJA (sem idCaixa).");
        }
        int aplicadoLimite = limite == null ? LIMITE_RANKING_PADRAO : limite;
        if (aplicadoLimite < 1 || aplicadoLimite > LIMITE_RANKING_MAXIMO) {
            throw new IllegalArgumentException("O limite deve estar entre 1 e " + LIMITE_RANKING_MAXIMO + ".");
        }
        String aplicadaOrdem = ordem == null || ordem.isBlank() ? RankingVendedoresDashboardDTO.FATURAMENTO
                : ordem.trim().toUpperCase(Locale.ROOT);
        Comparator<VendedorRankingDTO> porFaturamento = Comparator.comparing(VendedorRankingDTO::faturamentoLiquido);
        Comparator<VendedorRankingDTO> porQuantidade = Comparator.comparingLong(VendedorRankingDTO::quantidadeVendas);
        Comparator<VendedorRankingDTO> criterio = switch (aplicadaOrdem) {
            case RankingVendedoresDashboardDTO.FATURAMENTO -> porFaturamento.reversed().thenComparing(porQuantidade.reversed());
            case RankingVendedoresDashboardDTO.QUANTIDADE -> porQuantidade.reversed().thenComparing(porFaturamento.reversed());
            default -> throw new IllegalArgumentException("Ordem deve ser FATURAMENTO ou QUANTIDADE.");
        };
        Periodo periodo = periodo(dataInicio, dataFim);
        return cache.obterOuCalcular(DashboardCache.RANKING_VENDEDORES,
                DashboardCacheKeys.rankingVendedores(periodo.inicio(), periodo.fim(), aplicadaOrdem, aplicadoLimite),
                RankingVendedoresDashboardDTO.class,
                () -> calcularRanking(periodo, criterio, aplicadaOrdem, aplicadoLimite));
    }

    private RankingVendedoresDashboardDTO calcularRanking(Periodo periodo, Comparator<VendedorRankingDTO> criterio,
                                                          String aplicadaOrdem, int aplicadoLimite) {
        LocalDateTime start = periodo.inicio().atStartOfDay();
        LocalDateTime end = periodo.fim().plusDays(1).atStartOfDay();

        Map<Integer, Object[]> linhas = new HashMap<>();   // id -> [nome, ativo, quantidade, bruto, devolucoes]
        for (Object[] r : queries.vendasPorVendedor(start, end)) {
            linhas.put((Integer) r[0], new Object[]{r[1], r[2], ((Number) r[3]).longValue(), valor(r[4]), BigDecimal.ZERO});
        }
        for (Object[] r : queries.devolucoesPorVendedor(start, end)) {
            Object[] l = linhas.computeIfAbsent((Integer) r[0], id -> new Object[]{r[1], r[2], 0L, BigDecimal.ZERO, BigDecimal.ZERO});
            l[4] = ((BigDecimal) l[4]).add(valor(r[3]));
        }
        List<VendedorRankingDTO> vendedores = linhas.entrySet().stream()
                .map(en -> {
                    Object[] l = en.getValue();
                    BigDecimal bruto = (BigDecimal) l[3];
                    BigDecimal devolvido = (BigDecimal) l[4];
                    return new VendedorRankingDTO(en.getKey(), (String) l[0], !Boolean.FALSE.equals(l[1]),
                            (Long) l[2], bruto, devolvido, bruto.subtract(devolvido));
                })
                .sorted(criterio
                        .thenComparing(VendedorRankingDTO::nome, Comparator.nullsLast(String::compareToIgnoreCase))
                        .thenComparing(VendedorRankingDTO::idFuncionario))
                .limit(aplicadoLimite)
                .toList();
        return new RankingVendedoresDashboardDTO(new EscopoDashboardDTO(EscopoDashboardDTO.LOJA, null),
                periodo.inicio(), periodo.fim(), aplicadaOrdem, aplicadoLimite, vendedores);
    }

    private record Periodo(LocalDate inicio, LocalDate fim) {
    }

    /** Datas do calendário com as duas pontas incluídas; sem as duas datas, o dia de hoje. */
    private Periodo periodo(LocalDate dataInicio, LocalDate dataFim) {
        LocalDate hoje = LocalDate.now(clock);
        if ((dataInicio == null) != (dataFim == null)) {
            throw new IllegalArgumentException("Informe as duas datas (dataInicio e dataFim) ou nenhuma (hoje).");
        }
        LocalDate inicio = dataInicio == null ? hoje : dataInicio;
        LocalDate fim = dataFim == null ? hoje : dataFim;
        if (inicio.isAfter(fim)) {
            throw new IllegalArgumentException("A data inicial não pode ser depois da data final.");
        }
        if (LocalDate.MAX.equals(fim)) {
            throw new IllegalArgumentException("Data final fora do intervalo permitido.");
        }
        return new Periodo(inicio, fim);
    }

    /** Monta todos os baldes do período (os vazios com zero), juntando vendas e devoluções pelo começo do balde. */
    static List<PontoSerieDashboardDTO> serie(LocalDate inicio, LocalDate fim, boolean porHora,
                                              List<Object[]> vendas, List<Object[]> devolucoes) {
        Map<LocalDateTime, Object[]> vendasPorBalde = new HashMap<>();
        for (Object[] r : vendas) vendasPorBalde.put(balde(inicio, r[0]), r);
        Map<LocalDateTime, BigDecimal> devolucoesPorBalde = new HashMap<>();
        for (Object[] r : devolucoes) devolucoesPorBalde.merge(balde(inicio, r[0]), valor(r[2]), BigDecimal::add);

        List<PontoSerieDashboardDTO> pontos = new ArrayList<>();
        LocalDateTime fimExclusivo = fim.plusDays(1).atStartOfDay();
        for (LocalDateTime b = inicio.atStartOfDay(); b.isBefore(fimExclusivo); b = porHora ? b.plusHours(1) : b.plusDays(1)) {
            Object[] v = vendasPorBalde.get(b);
            long quantidade = v == null ? 0 : ((Number) v[1]).longValue();
            BigDecimal bruto = v == null ? BigDecimal.ZERO : valor(v[2]);
            BigDecimal devolvido = devolucoesPorBalde.getOrDefault(b, BigDecimal.ZERO);
            pontos.add(new PontoSerieDashboardDTO(b, quantidade, bruto, devolvido, bruto.subtract(devolvido)));
        }
        return pontos;
    }

    /** Hora (Integer, no dia de início: o período por hora é sempre um dia só) ou dia (LocalDate/java.sql.Date). */
    private static LocalDateTime balde(LocalDate inicio, Object chave) {
        if (chave instanceof Number hora) return inicio.atTime(hora.intValue(), 0);
        if (chave instanceof LocalDate dia) return dia.atStartOfDay();
        if (chave instanceof java.sql.Date dia) return dia.toLocalDate().atStartOfDay();
        if (chave instanceof LocalDateTime instante) return instante.toLocalDate().atStartOfDay();
        throw new IllegalStateException("Balde de série inesperado: " + chave);
    }

    /**
     * Produtos com necessidade de reposição (saldo ≤ mínimo), das categorias do alerta de estoque, do mais grave
     * para o menos grave (CRITICAL, HIGH, MEDIUM) e, dentro da gravidade, do mais distante do mínimo. É o estoque
     * de agora: não depende de período nem de caixa.
     */
    public List<ReposicaoProdutoDTO> reposicao() {
        return queries.precisamReposicao(CATEGORIAS_REPOSICAO).stream()
                .map(DashboardService::paraReposicao)
                .filter(r -> r != null)
                .sorted(Comparator.comparing((ReposicaoProdutoDTO r) -> GravidadeEstoque.valueOf(r.gravidade()))
                        .thenComparingInt(r -> r.saldo() - r.minimo())
                        .thenComparing(ReposicaoProdutoDTO::nome, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
    }

    private static ReposicaoProdutoDTO paraReposicao(Produto p) {
        GravidadeEstoque gravidade = GravidadeEstoque.classificar(p.getQtdUnidade(), p.getQtdMinimo());
        if (gravidade == null) {
            return null;
        }
        return new ReposicaoProdutoDTO(p.getIdProduto(), p.getNome(), p.getCategoria().getCategoria().name(),
                p.getQtdUnidade(), p.getQtdMinimo(), gravidade.name(), gravidade.getMensagem());
    }

    private EscopoDashboardDTO escopo(String escopo, Integer idCaixa) {
        String tipo = escopo == null || escopo.isBlank() ? EscopoDashboardDTO.LOJA : escopo.trim().toUpperCase(Locale.ROOT);
        switch (tipo) {
            case EscopoDashboardDTO.LOJA -> {
                if (idCaixa != null) {
                    throw new IllegalArgumentException("Para filtrar por caixa, use escopo=CAIXA com idCaixa.");
                }
                return new EscopoDashboardDTO(EscopoDashboardDTO.LOJA, null);
            }
            case EscopoDashboardDTO.CAIXA -> {
                if (idCaixa == null || idCaixa < 1) {
                    throw new IllegalArgumentException("O escopo CAIXA exige idCaixa maior que zero.");
                }
                Caixa encontrado = caixaRepository.findById(idCaixa)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado"));
                verificarPosse(encontrado);
                return new EscopoDashboardDTO(EscopoDashboardDTO.CAIXA, idCaixa);
            }
            default -> throw new IllegalArgumentException("Escopo deve ser LOJA ou CAIXA.");
        }
    }

    /** Mesma regra do relatório de caixa: caixa_abrir_fechar vê qualquer caixa; os demais, só os próprios. */
    private void verificarPosse(Caixa caixa) {
        if (UsuarioLogado.temPermissao(PermissaoCodigo.CAIXA_ABRIR_FECHAR)) {
            return;
        }
        Integer idLogado = UsuarioLogado.email()
                .flatMap(funcionarioRepository::findByEmail)
                .map(f -> f.getIdFuncionario())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        if (caixa.getResponsavel() == null || !idLogado.equals(caixa.getResponsavel().getIdFuncionario())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você só pode ver o dashboard do seu próprio caixa.");
        }
    }

    private static BigDecimal valor(Object v) {
        return v == null ? BigDecimal.ZERO : (BigDecimal) v;
    }
}
