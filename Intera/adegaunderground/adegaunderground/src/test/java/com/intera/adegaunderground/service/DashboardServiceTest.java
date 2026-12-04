package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.ReposicaoProdutoDTO;
import com.intera.adegaunderground.dto.ResumoVendasDashboardDTO;
import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.entity.Categoria;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.GravidadeEstoque;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.DashboardQueryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Dashboard (item 12) com as consultas simuladas; a JPQL é compilada em DashboardQueryTest. */
class DashboardServiceTest {
    private DashboardQueryRepository queries;
    private CaixaRepository registers;
    private DashboardService service;

    private static final LocalDateTime DAY_START = LocalDateTime.of(2026, 12, 4, 0, 0);
    private static final LocalDateTime NEXT_DAY = LocalDateTime.of(2026, 12, 5, 0, 0);

    @BeforeEach
    void setUp() {
        queries = mock(DashboardQueryRepository.class);
        registers = mock(CaixaRepository.class);
        Clock today = Clock.fixed(Instant.parse("2026-12-04T15:00:00Z"), ZoneId.of("America/Sao_Paulo"));
        service = new DashboardService(queries, registers, today);
        when(queries.vendas(any(), any(), any())).thenReturn(new Object[]{0L, BigDecimal.ZERO});
        when(queries.devolucoes(any(), any(), any())).thenReturn(BigDecimal.ZERO);
        when(queries.semDivisaoRegistrada(any(), any(), any())).thenReturn(BigDecimal.ZERO);
        when(queries.formasPagamento(any(), any(), any())).thenReturn(List.of());
    }

    private static TotalFormaPagamentoDTO form(String code, boolean cash, boolean credit, long count, String applied) {
        return new TotalFormaPagamentoDTO(code, code, cash, credit, count, new BigDecimal(applied), BigDecimal.ZERO);
    }

    @Test
    void withoutDatesTheSummaryIsForTodayAndTheWholeStore() {
        ResumoVendasDashboardDTO r = service.resumoVendas(null, null, null, null);

        assertEquals(LocalDate.of(2026, 12, 4), r.dataInicio());
        assertEquals(LocalDate.of(2026, 12, 4), r.dataFim());
        assertEquals("LOJA", r.escopo().tipo());
        assertNull(r.escopo().idCaixa());
        verify(queries).vendas(DAY_START, NEXT_DAY, null);
        verify(queries).devolucoes(DAY_START, NEXT_DAY, null);
    }

    @Test
    void periodIncludesBothDaysAndCashRegisterScopeIsAppliedToEveryQuery() {
        when(registers.existsById(5)).thenReturn(true);

        ResumoVendasDashboardDTO r = service.resumoVendas(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3), "caixa", 5);

        LocalDateTime start = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 4, 0, 0);
        verify(queries).vendas(start, end, 5);
        verify(queries).itens(start, end, 5);
        verify(queries).devolucoes(start, end, 5);
        verify(queries).formasPagamento(start, end, 5);
        verify(queries).semDivisaoRegistrada(start, end, 5);
        assertEquals("CAIXA", r.escopo().tipo());
        assertEquals(5, r.escopo().idCaixa());
    }

    @Test
    void grossReturnsAndNetComeAsSeparateFields() {
        when(queries.vendas(any(), any(), any())).thenReturn(new Object[]{12L, new BigDecimal("830.50")});
        when(queries.itens(any(), any(), any())).thenReturn(31L);
        when(queries.devolucoes(any(), any(), any())).thenReturn(new BigDecimal("45.00"));

        ResumoVendasDashboardDTO r = service.resumoVendas(null, null, "LOJA", null);

        assertEquals(new BigDecimal("830.50"), r.faturamentoBruto());
        assertEquals(new BigDecimal("45.00"), r.devolucoes());
        assertEquals(new BigDecimal("785.50"), r.faturamentoLiquido());
        assertEquals(12, r.quantidadeVendas());
        assertEquals(31, r.quantidadeItens());
    }

    @Test
    void paymentDistributionKeepsCreditSeparateAndAddsUpToGross() {
        when(queries.vendas(any(), any(), any())).thenReturn(new Object[]{5L, new BigDecimal("200.00")});
        when(queries.formasPagamento(any(), any(), any())).thenReturn(List.of(
                form("DINHEIRO", true, false, 2, "70.00"),
                form("PIX", false, false, 2, "60.00"),
                form("FIADO", false, true, 1, "40.00")));
        when(queries.semDivisaoRegistrada(any(), any(), any())).thenReturn(new BigDecimal("30.00"));

        ResumoVendasDashboardDTO r = service.resumoVendas(null, null, null, null);

        assertEquals(List.of("DINHEIRO", "PIX"), r.formasPagamento().stream().map(TotalFormaPagamentoDTO::forma).toList());
        assertEquals(new BigDecimal("40.00"), r.fiado());
        assertEquals(new BigDecimal("30.00"), r.semFormaRegistrada());
        BigDecimal soma = r.formasPagamento().stream().map(TotalFormaPagamentoDTO::valorAplicado)
                .reduce(r.fiado().add(r.semFormaRegistrada()), BigDecimal::add);
        assertEquals(0, soma.compareTo(r.faturamentoBruto()));
    }

    @Test
    void emptyPeriodGivesZerosNotNulls() {
        when(queries.vendas(any(), any(), any())).thenReturn(new Object[]{0L, null});
        when(queries.devolucoes(any(), any(), any())).thenReturn(null);

        ResumoVendasDashboardDTO r = service.resumoVendas(null, null, null, null);

        assertEquals(BigDecimal.ZERO, r.faturamentoBruto());
        assertEquals(BigDecimal.ZERO, r.faturamentoLiquido());
        assertEquals(BigDecimal.ZERO, r.fiado());
        assertTrue(r.formasPagamento().isEmpty());
    }

    @Test
    void scopeAndPeriodMustBeConsistent() {
        LocalDate d = LocalDate.of(2026, 12, 3);
        assertThrows(IllegalArgumentException.class, () -> service.resumoVendas(null, null, "LOJA", 5));
        assertThrows(IllegalArgumentException.class, () -> service.resumoVendas(null, null, null, 5));
        assertThrows(IllegalArgumentException.class, () -> service.resumoVendas(null, null, "CAIXA", null));
        assertThrows(IllegalArgumentException.class, () -> service.resumoVendas(null, null, "CAIXA", 0));
        assertThrows(IllegalArgumentException.class, () -> service.resumoVendas(null, null, "TURNO", null));
        assertThrows(IllegalArgumentException.class, () -> service.resumoVendas(d, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.resumoVendas(d, d.minusDays(1), null, null));
        assertThrows(IllegalArgumentException.class, () -> service.resumoVendas(d, LocalDate.MAX, null, null));
        ResponseStatusException notFound = assertThrows(ResponseStatusException.class,
                () -> service.resumoVendas(null, null, "CAIXA", 404));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
        verify(queries, never()).vendas(any(), any(), any());
    }

    private static Produto product(int id, String name, CategoriaBebida category, int stock, int minimum) {
        Categoria c = new Categoria();
        c.setCategoria(category);
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome(name);
        p.setCategoria(c);
        p.setQtdUnidade(stock);
        p.setQtdMinimo(minimum);
        return p;
    }

    @Test
    void severityFollowsTheStockAlertRule() {
        assertEquals(GravidadeEstoque.CRITICAL, GravidadeEstoque.classificar(-1, 5));
        assertEquals(GravidadeEstoque.HIGH, GravidadeEstoque.classificar(0, 5));
        assertEquals(GravidadeEstoque.HIGH, GravidadeEstoque.classificar(0, 0));
        assertEquals(GravidadeEstoque.MEDIUM, GravidadeEstoque.classificar(5, 5));
        assertEquals(GravidadeEstoque.MEDIUM, GravidadeEstoque.classificar(1, 5));
        assertNull(GravidadeEstoque.classificar(6, 5));
    }

    @Test
    void restockListsTheAlertCategoriesFromMostToLeastSevere() {
        when(queries.precisamReposicao(DashboardService.CATEGORIAS_REPOSICAO)).thenReturn(List.of(
                product(1, "Gelo", CategoriaBebida.DIVERSOS, 3, 5),
                product(2, "Heineken", CategoriaBebida.BEBIDA_UNIDADE, 0, 12),
                product(3, "Red Label", CategoriaBebida.BEBIDA_UNIDADE, -2, 2),
                product(4, "Brahma", CategoriaBebida.BEBIDA_UNIDADE, 1, 24)));

        List<ReposicaoProdutoDTO> list = service.reposicao();

        assertEquals(List.of(3, 2, 4, 1), list.stream().map(ReposicaoProdutoDTO::idProduto).toList());
        assertEquals(List.of("CRITICAL", "HIGH", "MEDIUM", "MEDIUM"), list.stream().map(ReposicaoProdutoDTO::gravidade).toList());
        assertEquals("Estoque negativo, provável entrada não registrada", list.get(0).mensagem());
        assertEquals("BEBIDA_UNIDADE", list.get(0).categoria());
        assertEquals(DashboardService.CATEGORIAS_REPOSICAO,
                java.util.Set.of(CategoriaBebida.BEBIDA_UNIDADE, CategoriaBebida.DIVERSOS));
    }
}
