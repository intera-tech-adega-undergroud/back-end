package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.PontoSerieDashboardDTO;
import com.intera.adegaunderground.dto.ProdutoMaisVendidoDTO;
import com.intera.adegaunderground.dto.ReposicaoProdutoDTO;
import com.intera.adegaunderground.dto.ResumoVendasDashboardDTO;
import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Categoria;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.GravidadeEstoque;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.DashboardQueryRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Dashboard (item 12) com as consultas simuladas; a JPQL é compilada em DashboardQueryTest. */
class DashboardServiceTest {
    private DashboardQueryRepository queries;
    private CaixaRepository registers;
    private FuncionarioRepository employees;
    private DashboardService service;

    private static final LocalDateTime DAY_START = LocalDateTime.of(2026, 12, 4, 0, 0);
    private static final LocalDateTime NEXT_DAY = LocalDateTime.of(2026, 12, 5, 0, 0);

    @BeforeEach
    void setUp() {
        queries = mock(DashboardQueryRepository.class);
        registers = mock(CaixaRepository.class);
        employees = mock(FuncionarioRepository.class);
        Clock today = Clock.fixed(Instant.parse("2026-12-04T15:00:00Z"), ZoneId.of("America/Sao_Paulo"));
        service = new DashboardService(queries, registers, employees, today);
        loginWith("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO, PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        when(queries.vendas(any(), any(), any())).thenReturn(new Object[]{0L, BigDecimal.ZERO});
        when(queries.devolucoes(any(), any(), any())).thenReturn(BigDecimal.ZERO);
        when(queries.semDivisaoRegistrada(any(), any(), any())).thenReturn(BigDecimal.ZERO);
        when(queries.formasPagamento(any(), any(), any())).thenReturn(List.of());
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    private static void loginWith(String email, String... permissions) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(email, null,
                Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList()));
    }

    private Funcionario employee(int id, String email) {
        Funcionario f = new Funcionario();
        f.setIdFuncionario(id);
        f.setEmail(email);
        when(employees.findByEmail(email)).thenReturn(Optional.of(f));
        return f;
    }

    private void register(int id, Funcionario owner) {
        Caixa c = new Caixa();
        c.setIdCaixa(id);
        c.setResponsavel(owner);
        when(registers.findById(id)).thenReturn(Optional.of(c));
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
        register(5, employee(9, "joao@adega.com"));

        ResumoVendasDashboardDTO r = service.resumoVendas(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3), "caixa", 5);

        LocalDateTime start = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 4, 0, 0);
        verify(queries).vendas(start, end, 5);
        verify(queries).itens(start, end, 5);
        verify(queries).devolucoes(start, end, 5);
        verify(queries).formasPagamento(start, end, 5);
        verify(queries).semDivisaoRegistrada(start, end, 5);
        verify(queries).canceladas(start, end, 5);
        verify(queries).serieVendas(start, end, 5, false);
        verify(queries).serieDevolucoes(start, end, 5, false);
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
    void summaryBringsNetItemsCoverageAndGrossProfitFromTheCostQueries() {
        when(queries.vendas(any(), any(), any())).thenReturn(new Object[]{3L, new BigDecimal("100.00")});
        when(queries.itens(any(), any(), any())).thenReturn(10L);
        when(queries.devolucoes(any(), any(), any())).thenReturn(new BigDecimal("30.00"));
        when(queries.custoVendido(any(), any(), any()))
                .thenReturn(new Object[]{new BigDecimal("100.00"), new BigDecimal("100.00"), new BigDecimal("60.00"), 0L, 4L});
        when(queries.custoDevolvido(any(), any(), any()))
                .thenReturn(new Object[]{new BigDecimal("30.00"), new BigDecimal("30.00"), new BigDecimal("18.00"), 0L, 1L, 2L});

        ResumoVendasDashboardDTO r = service.resumoVendas(null, null, null, null);

        assertEquals(10, r.quantidadeItens());
        assertEquals(8, r.quantidadeItensLiquida());
        assertEquals(new BigDecimal("100.00"), r.coberturaCusto());
        assertEquals(new BigDecimal("28.00"), r.lucroBrutoEstimado());   // 70 − (60 − 18)
        verify(queries).custoVendido(DAY_START, NEXT_DAY, null);
        verify(queries).custoDevolvido(DAY_START, NEXT_DAY, null);
    }

    @Test
    void summaryWithAnItemWithoutCostHasPartialCoverageAndNoProfit() {
        when(queries.vendas(any(), any(), any())).thenReturn(new Object[]{2L, new BigDecimal("80.00")});
        when(queries.itens(any(), any(), any())).thenReturn(3L);
        when(queries.custoVendido(any(), any(), any()))
                .thenReturn(new Object[]{new BigDecimal("80.00"), new BigDecimal("60.00"), 30, 1, 2L});

        ResumoVendasDashboardDTO r = service.resumoVendas(null, null, null, null);

        assertEquals(3, r.quantidadeItensLiquida());
        assertEquals(new BigDecimal("75.00"), r.coberturaCusto());
        assertNull(r.lucroBrutoEstimado());
    }

    @Test
    void summaryWithoutItemsHasNoCoverage() {
        ResumoVendasDashboardDTO r = service.resumoVendas(null, null, null, null);
        assertNull(r.coberturaCusto());
        assertNull(r.lucroBrutoEstimado());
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
        when(registers.findById(404)).thenReturn(Optional.empty());
        ResponseStatusException notFound = assertThrows(ResponseStatusException.class,
                () -> service.resumoVendas(null, null, "CAIXA", 404));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
        verify(queries, never()).vendas(any(), any(), any());
    }

    // ---- posse do caixa no escopo CAIXA ----

    @Test
    void withoutOpenCloseRegisterPermissionOnlyOwnRegisterIsVisible() {
        loginWith("joao@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        Funcionario joao = employee(9, "joao@adega.com");
        register(5, joao);
        register(6, employee(3, "maria@adega.com"));

        assertEquals(5, service.resumoVendas(null, null, "CAIXA", 5).escopo().idCaixa());

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.resumoVendas(null, null, "CAIXA", 6));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        verify(queries, never()).vendas(any(), any(), eq(6));
    }

    @Test
    void openCloseRegisterPermissionSeesAnyRegister() {
        register(6, employee(3, "maria@adega.com"));

        assertEquals("CAIXA", service.resumoVendas(null, null, "CAIXA", 6).escopo().tipo());
        verify(employees, never()).findByEmail(any());
    }

    @Test
    void storeScopeIsNotRestrictedByRegisterOwnership() {
        loginWith("joao@adega.com", PermissaoCodigo.VENDAS_HISTORICO);

        assertEquals("LOJA", service.resumoVendas(null, null, null, null).escopo().tipo());
    }

    // ---- canceladas e série ----

    @Test
    void cancelledSalesAreCountedSeparately() {
        when(queries.vendas(any(), any(), any())).thenReturn(new Object[]{4L, new BigDecimal("100.00")});
        when(queries.canceladas(DAY_START, NEXT_DAY, null)).thenReturn(2L);

        ResumoVendasDashboardDTO r = service.resumoVendas(null, null, null, null);

        assertEquals(2, r.quantidadeCanceladas());
        assertEquals(4, r.quantidadeVendas());
    }

    @Test
    void singleDayGivesAnHourlySeriesWith24Buckets() {
        when(queries.serieVendas(DAY_START, NEXT_DAY, null, true)).thenReturn(List.<Object[]>of(
                new Object[]{14, 3L, new BigDecimal("90.00")}, new Object[]{21, 1L, new BigDecimal("15.00")}));
        when(queries.serieDevolucoes(DAY_START, NEXT_DAY, null, true)).thenReturn(List.<Object[]>of(
                new Object[]{14, 1L, new BigDecimal("10.00")}, new Object[]{22, 1L, new BigDecimal("5.00")}));

        ResumoVendasDashboardDTO r = service.resumoVendas(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 4), null, null);

        assertEquals("HORA", r.granularidadeSerie());
        assertEquals(24, r.serie().size());
        assertEquals(LocalDateTime.of(2026, 12, 4, 0, 0), r.serie().get(0).inicio());
        PontoSerieDashboardDTO h14 = r.serie().get(14);
        assertEquals(LocalDateTime.of(2026, 12, 4, 14, 0), h14.inicio());
        assertEquals(3, h14.quantidadeVendas());
        assertEquals(new BigDecimal("80.00"), h14.faturamentoLiquido());
        // Devolução numa hora sem venda: líquido negativo naquela hora.
        assertEquals(new BigDecimal("-5.00"), r.serie().get(22).faturamentoLiquido());
        assertEquals(BigDecimal.ZERO, r.serie().get(3).faturamentoBruto());
        verify(queries, never()).serieVendas(any(), any(), any(), eq(false));
    }

    @Test
    void severalDaysGiveADailySeriesWithEveryDayIncludingEmptyOnes() {
        LocalDate d1 = LocalDate.of(2026, 11, 30);
        LocalDate d3 = LocalDate.of(2026, 12, 2);
        when(queries.serieVendas(any(), any(), any(), eq(false))).thenReturn(List.<Object[]>of(
                new Object[]{d1, 2L, new BigDecimal("40.00")},
                new Object[]{java.sql.Date.valueOf(d3), 1L, new BigDecimal("12.50")}));
        when(queries.serieDevolucoes(any(), any(), any(), eq(false))).thenReturn(List.<Object[]>of(
                new Object[]{d3, 1L, new BigDecimal("2.50")}));

        ResumoVendasDashboardDTO r = service.resumoVendas(d1, d3, null, null);

        assertEquals("DIA", r.granularidadeSerie());
        assertEquals(List.of(d1.atStartOfDay(), d1.plusDays(1).atStartOfDay(), d3.atStartOfDay()),
                r.serie().stream().map(PontoSerieDashboardDTO::inicio).toList());
        assertEquals(List.of(2L, 0L, 1L), r.serie().stream().map(PontoSerieDashboardDTO::quantidadeVendas).toList());
        assertEquals(new BigDecimal("10.00"), r.serie().get(2).faturamentoLiquido());
        verify(queries).serieVendas(d1.atStartOfDay(), d3.plusDays(1).atStartOfDay(), null, false);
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

    // ---- Mais vendidos (item 12, desejável) ----

    private static Object[] row(int id, String name, CategoriaBebida type, long qty, String value) {
        return new Object[]{id, name, type, qty, new BigDecimal(value)};
    }

    @Test
    void topProductsDefaultToTodayStoreAndTenAndMapTheRows() {
        when(queries.maisVendidos(DAY_START, NEXT_DAY, null)).thenReturn(List.of(
                row(3, "Dose de Gin", CategoriaBebida.BEBIDA_FRACIONADA, 12L, "180.00"),
                row(9, "Combo Gelo", CategoriaBebida.COMBO, 2L, "90.00"),
                row(4, "Sem categoria", null, 1L, "5.00")));

        var r = service.maisVendidos(null, null, null, null, null);

        assertEquals("LOJA", r.escopo().tipo());
        assertNull(r.escopo().idCaixa());
        assertEquals(LocalDate.of(2026, 12, 4), r.dataInicio());
        assertEquals(LocalDate.of(2026, 12, 4), r.dataFim());
        assertEquals(10, r.limite());
        assertEquals(List.of(3, 9, 4), r.produtos().stream().map(p -> p.idProduto()).toList());
        assertEquals("BEBIDA_FRACIONADA", r.produtos().get(0).categoria());
        assertEquals(12L, r.produtos().get(0).quantidade());
        assertEquals(new BigDecimal("180.00"), r.produtos().get(0).valor());
        assertEquals("COMBO", r.produtos().get(1).categoria());
        assertNull(r.produtos().get(2).categoria());
    }

    @Test
    void topProductsUseThePeriodScopeAndLimitOfTheRequest() {
        register(5, null);
        when(queries.maisVendidos(any(), any(), any())).thenReturn(List.of());

        var r = service.maisVendidos(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4), "caixa", 5, 50);

        verify(queries).maisVendidos(LocalDateTime.of(2026, 12, 1, 0, 0), NEXT_DAY, 5);
        verify(queries).devolvidosPorProduto(LocalDateTime.of(2026, 12, 1, 0, 0), NEXT_DAY, 5);
        assertEquals("CAIXA", r.escopo().tipo());
        assertEquals(50, r.limite());
        assertTrue(r.produtos().isEmpty());
    }

    @Test
    void topProductsLimitMustBeBetweenOneAndFifty() {
        for (int invalid : new int[]{0, -1, 51}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> service.maisVendidos(null, null, null, null, invalid));
            assertTrue(e.getMessage().contains("50"));
        }
        verify(queries, never()).maisVendidos(any(), any(), any());
    }

    @Test
    void topProductsValidateThePeriodAndScopeLikeTheSummary() {
        assertThrows(IllegalArgumentException.class,
                () -> service.maisVendidos(LocalDate.of(2026, 12, 4), null, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.maisVendidos(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 4), null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.maisVendidos(null, null, "CAIXA", null, null));
        assertThrows(IllegalArgumentException.class, () -> service.maisVendidos(null, null, "LOJA", 5, null));
        verify(queries, never()).maisVendidos(any(), any(), any());
    }

    @Test
    void topProductsFollowTheRegisterOwnershipRule() {
        loginWith("joao@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        register(5, employee(9, "joao@adega.com"));
        register(6, employee(3, "maria@adega.com"));

        assertEquals(5, service.maisVendidos(null, null, "CAIXA", 5, null).escopo().idCaixa());
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.maisVendidos(null, null, "CAIXA", 6, null));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        verify(queries, never()).maisVendidos(any(), any(), eq(6));
    }

    // ---- Mais vendidos líquidos de devoluções parciais ----

    private static Object[] returned(int id, long qty, String value) {
        return new Object[]{id, qty, new BigDecimal(value)};
    }

    @Test
    void topProductsWithoutReturnsStayAsTheGrossRanking() {
        when(queries.maisVendidos(DAY_START, NEXT_DAY, null)).thenReturn(List.of(
                row(7, "Coca", CategoriaBebida.BEBIDA_UNIDADE, 5L, "25.00"),
                row(3, "Dose de Gin", CategoriaBebida.BEBIDA_FRACIONADA, 2L, "30.00")));

        var r = service.maisVendidos(null, null, null, null, null);

        assertEquals(List.of(
                new ProdutoMaisVendidoDTO(7, "Coca", "BEBIDA_UNIDADE", 5L, new BigDecimal("25.00")),
                new ProdutoMaisVendidoDTO(3, "Dose de Gin", "BEBIDA_FRACIONADA", 2L, new BigDecimal("30.00"))),
                r.produtos());
        verify(queries).devolvidosPorProduto(DAY_START, NEXT_DAY, null);
    }

    @Test
    void partialReturnIsDiscountedFromQuantityAndValue() {
        // 3 Coca + 2 no fiado = 5 (R$ 25); 1 devolvida (R$ 5) ⇒ 4 e R$ 20.
        when(queries.maisVendidos(DAY_START, NEXT_DAY, null)).thenReturn(List.of(
                row(7, "Coca", CategoriaBebida.BEBIDA_UNIDADE, 5L, "25.00"),
                row(8, "Heineken", CategoriaBebida.BEBIDA_UNIDADE, 4L, "40.00")));
        when(queries.devolvidosPorProduto(DAY_START, NEXT_DAY, null)).thenReturn(List.<Object[]>of(returned(7, 1L, "5.00")));

        var r = service.maisVendidos(null, null, null, null, null);

        assertEquals(List.of(
                new ProdutoMaisVendidoDTO(8, "Heineken", "BEBIDA_UNIDADE", 4L, new BigDecimal("40.00")),
                new ProdutoMaisVendidoDTO(7, "Coca", "BEBIDA_UNIDADE", 4L, new BigDecimal("20.00"))),
                r.produtos());
    }

    @Test
    void fullyReturnedProductLeavesTheRankingAndTheLimitIsAppliedAfterTheDiscount() {
        // Bruto: Coca 5, Heineken 4, Gelo 3. Coca devolvida inteira; com limite 2 entram Heineken e Gelo.
        when(queries.maisVendidos(DAY_START, NEXT_DAY, null)).thenReturn(List.of(
                row(7, "Coca", CategoriaBebida.BEBIDA_UNIDADE, 5L, "25.00"),
                row(8, "Heineken", CategoriaBebida.BEBIDA_UNIDADE, 4L, "40.00"),
                row(9, "Gelo", CategoriaBebida.DIVERSOS, 3L, "15.00")));
        when(queries.devolvidosPorProduto(DAY_START, NEXT_DAY, null)).thenReturn(List.<Object[]>of(returned(7, 5L, "25.00")));

        var r = service.maisVendidos(null, null, null, null, 2);

        assertEquals(List.of(8, 9), r.produtos().stream().map(ProdutoMaisVendidoDTO::idProduto).toList());
        assertEquals(2, r.limite());
    }

    @Test
    void returnsFollowTheSummaryRuleByReturnDateAndRegister() {
        // Devolução feita hoje, no caixa 5, de uma venda de outro dia: entra no período da devolução (como no
        // resumo). Produto devolvido que não foi vendido no período só teria saldo negativo e não aparece.
        register(5, null);
        when(queries.maisVendidos(DAY_START, NEXT_DAY, 5)).thenReturn(List.<Object[]>of(
                row(7, "Coca", CategoriaBebida.BEBIDA_UNIDADE, 3L, "15.00")));
        when(queries.devolvidosPorProduto(DAY_START, NEXT_DAY, 5)).thenReturn(List.<Object[]>of(
                returned(7, 2L, "10.00"), returned(8, 1L, "10.00")));

        var r = service.maisVendidos(null, null, "CAIXA", 5, null);

        assertEquals(List.of(new ProdutoMaisVendidoDTO(7, "Coca", "BEBIDA_UNIDADE", 1L, new BigDecimal("5.00"))),
                r.produtos());
        verify(queries).devolvidosPorProduto(DAY_START, NEXT_DAY, 5);
    }

    @Test
    void topProductsQueriesKeepCancelledSalesOutAndUseTheReturnDateAndRegister() {
        String sales = com.intera.adegaunderground.repository.DashboardQueryRepository.TOP_PRODUCTS_JPQL;
        assertTrue(sales.contains("StatusVenda.CONCLUIDA"), sales);
        String returns = com.intera.adegaunderground.repository.DashboardQueryRepository.TOP_PRODUCTS_RETURNS_JPQL;
        assertTrue(returns.contains("d.criadoEm >= :start AND d.criadoEm < :end"), returns);
        assertTrue(returns.contains("d.caixa.idCaixa = :idCaixa"), returns);
    }

    // ---- Ranking por vendedor ----

    private static Object[] sellerSales(int id, String name, boolean active, long count, String gross) {
        return new Object[]{id, name, active, count, new BigDecimal(gross)};
    }

    private static Object[] sellerReturns(int id, String name, boolean active, String value) {
        return new Object[]{id, name, active, new BigDecimal(value)};
    }

    @Test
    void sellerRankingIsNetOfReturnsAndKeepsDeactivatedEmployees() {
        when(queries.vendasPorVendedor(DAY_START, NEXT_DAY)).thenReturn(List.of(
                sellerSales(4, "João Victor", true, 10, "500.00"),
                sellerSales(3, "Junior", true, 4, "450.00"),
                sellerSales(7, "Maria", false, 2, "300.00")));
        when(queries.devolucoesPorVendedor(DAY_START, NEXT_DAY)).thenReturn(List.of(
                sellerReturns(7, "Maria", false, "100.00"),
                sellerReturns(8, "Pedro", true, "20.00")));   // só devolução no período

        var r = service.rankingVendedores(null, null, null, null, null, null);

        assertEquals("LOJA", r.escopo().tipo());
        assertNull(r.escopo().idCaixa());
        assertEquals(LocalDate.of(2026, 12, 4), r.dataInicio());
        assertEquals("FATURAMENTO", r.ordem());
        assertEquals(10, r.limite());
        assertEquals(List.of(4, 3, 7, 8), r.vendedores().stream().map(v -> v.idFuncionario()).toList());
        var maria = r.vendedores().get(2);
        assertFalse(maria.ativo());
        assertEquals(2, maria.quantidadeVendas());
        assertEquals(new BigDecimal("300.00"), maria.faturamentoBruto());
        assertEquals(new BigDecimal("100.00"), maria.devolucoes());
        assertEquals(new BigDecimal("200.00"), maria.faturamentoLiquido());
        var pedro = r.vendedores().get(3);
        assertEquals(0, pedro.quantidadeVendas());
        assertEquals(new BigDecimal("-20.00"), pedro.faturamentoLiquido());
        assertTrue(r.vendedores().get(0).ativo());
        assertEquals(0, BigDecimal.ZERO.compareTo(r.vendedores().get(0).devolucoes()));
    }

    @Test
    void sellerRankingByQuantityAndLimit() {
        when(queries.vendasPorVendedor(LocalDateTime.of(2026, 12, 1, 0, 0), NEXT_DAY)).thenReturn(List.of(
                sellerSales(4, "João Victor", true, 10, "500.00"),
                sellerSales(3, "Junior", true, 4, "450.00"),
                sellerSales(5, "Ana", true, 10, "600.00")));
        when(queries.devolucoesPorVendedor(any(), any())).thenReturn(List.of());

        var r = service.rankingVendedores(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4), "loja", null, 2,
                "quantidade");

        assertEquals("QUANTIDADE", r.ordem());
        assertEquals(2, r.limite());
        // Empate em quantidade: desempata pelo faturamento líquido.
        assertEquals(List.of(5, 4), r.vendedores().stream().map(v -> v.idFuncionario()).toList());
    }

    @Test
    void sellerRankingErrors() {
        assertThrows(IllegalArgumentException.class,
                () -> service.rankingVendedores(null, null, "CAIXA", 5, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.rankingVendedores(null, null, null, 5, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.rankingVendedores(null, null, "OUTRO", null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.rankingVendedores(null, null, null, null, 0, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.rankingVendedores(null, null, null, null, 51, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.rankingVendedores(null, null, null, null, null, "NOME"));
        assertThrows(IllegalArgumentException.class,
                () -> service.rankingVendedores(LocalDate.of(2026, 12, 1), null, null, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.rankingVendedores(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 1), null, null, null, null));
        verifyNoInteractions(registers);
        verify(queries, never()).vendasPorVendedor(any(), any());
    }
}
