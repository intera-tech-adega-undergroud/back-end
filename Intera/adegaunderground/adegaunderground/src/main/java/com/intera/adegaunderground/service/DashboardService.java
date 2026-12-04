package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.EscopoDashboardDTO;
import com.intera.adegaunderground.dto.ReposicaoProdutoDTO;
import com.intera.adegaunderground.dto.ResumoVendasDashboardDTO;
import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.GravidadeEstoque;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.DashboardQueryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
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
    private final Clock clock;

    @Autowired
    public DashboardService(DashboardQueryRepository queries, CaixaRepository caixaRepository) {
        this(queries, caixaRepository, Clock.systemDefaultZone());
    }

    DashboardService(DashboardQueryRepository queries, CaixaRepository caixaRepository, Clock clock) {
        this.queries = queries;
        this.caixaRepository = caixaRepository;
        this.clock = clock;
    }

    /**
     * Resumo de vendas. Período: datas do calendário com as duas pontas incluídas; sem as duas datas, o dia de
     * hoje. Escopo explícito: LOJA (padrão, sem idCaixa) ou CAIXA (com idCaixa); a resposta devolve o aplicado.
     */
    public ResumoVendasDashboardDTO resumoVendas(LocalDate dataInicio, LocalDate dataFim, String escopo, Integer idCaixa) {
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
        EscopoDashboardDTO aplicado = escopo(escopo, idCaixa);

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

        return new ResumoVendasDashboardDTO(aplicado, inicio, fim, bruto, devolucoes, bruto.subtract(devolucoes),
                quantidadeVendas, queries.itens(start, end, caixa), formas, fiado,
                valor(queries.semDivisaoRegistrada(start, end, caixa)));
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
                if (!caixaRepository.existsById(idCaixa)) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado");
                }
                return new EscopoDashboardDTO(EscopoDashboardDTO.CAIXA, idCaixa);
            }
            default -> throw new IllegalArgumentException("Escopo deve ser LOJA ou CAIXA.");
        }
    }

    private static BigDecimal valor(Object v) {
        return v == null ? BigDecimal.ZERO : (BigDecimal) v;
    }
}
