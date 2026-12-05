package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.CaixaDTO;
import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.FecharCaixaDTO;
import com.intera.adegaunderground.dto.RelatorioCaixaDTO;
import com.intera.adegaunderground.dto.ResponsavelDTO;
import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.MovimentoCaixa;
import com.intera.adegaunderground.entity.StatusCaixa;
import com.intera.adegaunderground.entity.TipoMovimentoCaixa;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.CursorQueryRepository;
import com.intera.adegaunderground.repository.DescontosCaixa;
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.MovimentoCaixaRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.ResumoCaixa;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CaixaServiceTest {
    private CaixaRepository registers;
    private FuncionarioRepository employees;
    private EventoPagamentoRepository payments;
    private MovimentoCaixaRepository movements;
    private CursorQueryRepository queries;
    private CaixaService service;
    private Funcionario junior;

    @BeforeEach
    void setUp() {
        registers = mock(CaixaRepository.class);
        employees = mock(FuncionarioRepository.class);
        payments = mock(EventoPagamentoRepository.class);
        movements = mock(MovimentoCaixaRepository.class);
        queries = mock(CursorQueryRepository.class);
        when(movements.save(any(MovimentoCaixa.class))).thenAnswer(i -> i.getArgument(0));
        service = new CaixaService(registers, employees, payments, movements, queries);
        junior = employee(3, "Junior", "junior@adega.com");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("junior@adega.com", null, List.of()));
        when(registers.save(any(Caixa.class))).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private Funcionario employee(int id, String name, String email) {
        Funcionario f = new Funcionario();
        f.setIdFuncionario(id);
        f.setNomeUsuario(name);
        f.setEmail(email);
        when(employees.findByEmail(email)).thenReturn(Optional.of(f));
        return f;
    }

    private Caixa openRegister(int id) {
        Caixa c = new Caixa();
        c.setIdCaixa(id);
        c.setResponsavel(junior);
        c.setFundoInicial(new BigDecimal("100.00"));
        return c;
    }

    private void assertStatus(HttpStatus expected, org.junit.jupiter.api.function.Executable action) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, action).getStatusCode());
    }

    @Test
    void openingRecordsTheLoggedInUserAndTheStartingFund() {
        Caixa c = service.abrir(new BigDecimal("150"));

        assertSame(junior, c.getResponsavel());
        assertEquals(new BigDecimal("150.00"), c.getFundoInicial());
        assertEquals(StatusCaixa.ABERTO, c.getStatus());
        verify(employees).findParaTravar(3);
    }

    @Test
    void anEmployeeCannotHaveTwoOpenRegisters() {
        when(registers.existsByResponsavelIdFuncionarioAndStatus(3, StatusCaixa.ABERTO)).thenReturn(true);

        assertStatus(HttpStatus.CONFLICT, () -> service.abrir(BigDecimal.TEN));
        verify(registers, never()).save(any(Caixa.class));
    }

    @Test
    void differentEmployeesCanHaveRegistersOpenAtTheSameTime() {
        when(registers.existsByResponsavelIdFuncionarioAndStatus(3, StatusCaixa.ABERTO)).thenReturn(false);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("joao@adega.com", null, List.of()));
        employee(2, "Joao", "joao@adega.com");

        Caixa c = service.abrir(BigDecimal.TEN);

        assertEquals(2, c.getResponsavel().getIdFuncionario());
    }

    @Test
    void openingWithoutALoggedInUserIsForbidden() {
        SecurityContextHolder.clearContext();

        assertStatus(HttpStatus.FORBIDDEN, () -> service.abrir(BigDecimal.TEN));
    }

    @Test
    void closingStoresExpectedCountedAndDifference() {
        Caixa c = openRegister(5);
        when(registers.findParaFechar(5)).thenReturn(Optional.of(c));
        when(registers.calcularValorEsperado(5)).thenReturn(new BigDecimal("340.00"));

        Caixa fechado = service.fechar(5, new FecharCaixaDTO(new BigDecimal("335.50"), "  faltou troco  "));

        assertEquals(StatusCaixa.FECHADO, fechado.getStatus());
        assertEquals(new BigDecimal("340.00"), fechado.getValorEsperado());
        assertEquals(new BigDecimal("335.50"), fechado.getValorContado());
        assertEquals(new BigDecimal("-4.50"), fechado.getDiferenca());
        assertEquals("faltou troco", fechado.getObservacao());
        assertSame(junior, fechado.getFechadoPor());
        assertNotNull(fechado.getFechadoEm());
    }

    @Test
    void closingARegisterThatIsAlreadyClosedFails() {
        Caixa c = openRegister(5);
        c.setStatus(StatusCaixa.FECHADO);
        when(registers.findParaFechar(5)).thenReturn(Optional.of(c));

        assertStatus(HttpStatus.CONFLICT, () -> service.fechar(5, new FecharCaixaDTO(BigDecimal.ZERO, null)));
    }

    @Test
    void closingAnUnknownRegisterIsNotFound() {
        when(registers.findParaFechar(99)).thenReturn(Optional.empty());

        assertStatus(HttpStatus.NOT_FOUND, () -> service.fechar(99, new FecharCaixaDTO(BigDecimal.ZERO, null)));
    }

    @Test
    void saleRequiresAnOpenRegister() {
        Caixa fechado = openRegister(6);
        fechado.setStatus(StatusCaixa.FECHADO);
        when(registers.findParaVenda(6)).thenReturn(Optional.of(fechado));
        when(registers.findParaVenda(5)).thenReturn(Optional.of(openRegister(5)));
        when(registers.findParaVenda(404)).thenReturn(Optional.empty());

        assertEquals(5, service.exigirCaixaAberto(5).getIdCaixa());
        assertStatus(HttpStatus.CONFLICT, () -> service.exigirCaixaAberto(6));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.exigirCaixaAberto(404));
        assertThrows(IllegalArgumentException.class, () -> service.exigirCaixaAberto(null));
    }

    @Test
    void responsiblesAreTheActiveEmployeesWhoCanSell() {
        Funcionario joao = employee(2, "Joao", "joao@adega.com");
        when(employees.findAtivosComPermissao(PermissaoCodigo.VENDAS_REGISTRAR)).thenReturn(List.of(junior, joao));

        List<ResponsavelDTO> list = service.listarResponsaveis();

        assertEquals(List.of(new ResponsavelDTO(3, "Junior"), new ResponsavelDTO(2, "Joao")), list);
    }

    @Test
    void closingSummaryListsTheTotalPerPaymentMethodOfTheRegister() {
        List<TotalFormaPagamentoDTO> split = List.of(
                new TotalFormaPagamentoDTO("DINHEIRO", "Dinheiro", true, false, 2L, new BigDecimal("30.00"), new BigDecimal("5.00")),
                new TotalFormaPagamentoDTO("PIX", "Pix", false, false, 1L, new BigDecimal("20.00"), new BigDecimal("0.00")));
        when(payments.totaisPorFormaNoCaixa(7)).thenReturn(split);

        assertEquals(split, service.totaisPorForma(7));
    }

    @Test
    void withdrawalRecordsUserTimeAndReason() {
        Caixa c = openRegister(5);
        when(registers.findParaMovimentar(5)).thenReturn(Optional.of(c));
        when(registers.calcularValorEsperado(5)).thenReturn(new BigDecimal("300.00"));

        MovimentoCaixa m = service.registrarSangria(5, new BigDecimal("200"), "  depósito no banco ");

        assertEquals(TipoMovimentoCaixa.SANGRIA, m.getTipo());
        assertEquals(new BigDecimal("200.00"), m.getValor());
        assertEquals("depósito no banco", m.getMotivo());
        assertSame(junior, m.getFuncionario());
        assertSame(c, m.getCaixa());
        assertNotNull(m.getCriadoEm());
        assertNull(m.getIdEvento());
    }

    @Test
    void withdrawalCanTakeAllTheCashButNotMore() {
        Caixa c = openRegister(5);
        when(registers.findParaMovimentar(5)).thenReturn(Optional.of(c));
        when(registers.calcularValorEsperado(5)).thenReturn(new BigDecimal("150.00"));

        assertEquals(new BigDecimal("150.00"), service.registrarSangria(5, new BigDecimal("150"), "x").getValor());
        assertStatus(HttpStatus.CONFLICT, () -> service.registrarSangria(5, new BigDecimal("150.01"), "x"));
    }

    @Test
    void withdrawalWithoutSalesUsesTheStartingFundAsTheCashInTheDrawer() {
        Caixa c = openRegister(5);
        when(registers.findParaMovimentar(5)).thenReturn(Optional.of(c));
        when(registers.calcularValorEsperado(5)).thenReturn(null);

        assertStatus(HttpStatus.CONFLICT, () -> service.registrarSangria(5, new BigDecimal("100.01"), "x"));
        assertEquals(new BigDecimal("100.00"), service.registrarSangria(5, new BigDecimal("100"), "x").getValor());
    }

    @Test
    void movementsOnAClosedOrUnknownRegisterAreRejected() {
        Caixa fechado = openRegister(6);
        fechado.setStatus(StatusCaixa.FECHADO);
        when(registers.findParaMovimentar(6)).thenReturn(Optional.of(fechado));
        when(registers.findParaMovimentar(404)).thenReturn(Optional.empty());

        assertStatus(HttpStatus.CONFLICT, () -> service.registrarSangria(6, BigDecimal.ONE, "x"));
        assertStatus(HttpStatus.CONFLICT, () -> service.registrarEntradaAdicional(6, BigDecimal.ONE, "x"));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.registrarSangria(404, BigDecimal.ONE, "x"));
        verify(movements, never()).save(any());
    }

    @Test
    void additionalEntryIsRecordedWithoutASale() {
        Caixa c = openRegister(5);
        when(registers.findParaMovimentar(5)).thenReturn(Optional.of(c));

        MovimentoCaixa m = service.registrarEntradaAdicional(5, new BigDecimal("50"), "reforço de troco");

        assertEquals(TipoMovimentoCaixa.ENTRADA_ADICIONAL, m.getTipo());
        assertEquals(new BigDecimal("50.00"), m.getValor());
        assertNull(m.getIdEvento());
        assertSame(junior, m.getFuncionario());
    }

    @Test
    void cashRefundAlwaysBelongsToASale() {
        Caixa c = openRegister(5);
        c.setStatus(StatusCaixa.ABERTO);
        when(registers.calcularValorEsperado(5)).thenReturn(new BigDecimal("100.00"));

        MovimentoCaixa m = service.registrarDevolucaoDinheiro(c, 42, new BigDecimal("30"), "cliente desistiu", junior);

        assertEquals(TipoMovimentoCaixa.DEVOLUCAO_DINHEIRO, m.getTipo());
        assertEquals(42, m.getIdEvento());
        assertThrows(IllegalArgumentException.class,
                () -> service.registrarDevolucaoDinheiro(c, null, BigDecimal.ONE, "x", junior));
    }

    @Test
    void cashRefundCanTakeAllTheCashButNotMore() {
        Caixa c = openRegister(5);
        c.setStatus(StatusCaixa.ABERTO);
        when(registers.calcularValorEsperado(5)).thenReturn(new BigDecimal("30.00"));

        assertStatus(HttpStatus.CONFLICT,
                () -> service.registrarDevolucaoDinheiro(c, 42, new BigDecimal("30.01"), "x", junior));
        verify(movements, never()).save(any());
        assertEquals(new BigDecimal("30.00"),
                service.registrarDevolucaoDinheiro(c, 42, new BigDecimal("30"), "x", junior).getValor());
    }

    @Test
    void cashRefundFromAClosedRegisterIsRejected() {
        Caixa c = openRegister(5);
        c.setStatus(StatusCaixa.FECHADO);

        assertStatus(HttpStatus.CONFLICT,
                () -> service.registrarDevolucaoDinheiro(c, 42, BigDecimal.ONE, "x", junior));
        verify(movements, never()).save(any());
    }

    @Test
    void refundLockDoesNotRequireAnOpenRegisterButTheRegisterMustExist() {
        Caixa fechado = openRegister(6);
        fechado.setStatus(StatusCaixa.FECHADO);
        when(registers.findParaMovimentar(6)).thenReturn(Optional.of(fechado));
        when(registers.findParaMovimentar(404)).thenReturn(Optional.empty());

        assertSame(fechado, service.travarParaDevolucao(6));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.travarParaDevolucao(404));
    }

    @Test
    void reportShowsClosingDataSummaryPaymentsAndMovements() {
        Caixa c = openRegister(5);
        c.setStatus(StatusCaixa.FECHADO);
        c.setValorEsperado(new BigDecimal("250.00"));
        c.setValorContado(new BigDecimal("245.00"));
        c.setDiferenca(new BigDecimal("-5.00"));
        c.setObservacao("faltou troco");
        c.setFechadoPor(junior);
        when(registers.findById(5)).thenReturn(Optional.of(c));
        TotalFormaPagamentoDTO pix = new TotalFormaPagamentoDTO("PIX", "Pix", false, false, 2L,
                new BigDecimal("80.00"), BigDecimal.ZERO);
        when(payments.totaisPorFormaNoCaixa(5)).thenReturn(List.of(pix));
        MovimentoCaixa sangria = new MovimentoCaixa();
        sangria.setCaixa(c);
        sangria.setTipo(TipoMovimentoCaixa.SANGRIA);
        sangria.setValor(new BigDecimal("50.00"));
        sangria.setMotivo("banco");
        sangria.setFuncionario(junior);
        when(movements.findDoCaixa(5)).thenReturn(List.of(sangria));

        RelatorioCaixaDTO r = service.relatorio(5);

        assertEquals(new BigDecimal("-5.00"), r.caixa().diferenca());
        assertEquals(List.of(pix), r.caixa().pagamentos());
        assertEquals("faltou troco", r.observacao());
        assertEquals("Junior", r.fechadoPor());
        assertEquals(1, r.movimentos().size());
        assertEquals("SANGRIA", r.movimentos().get(0).tipo());
        assertEquals("banco", r.movimentos().get(0).motivo());
    }

    @Test
    void reportOfAnUnknownRegisterIsNotFound() {
        when(registers.findById(404)).thenReturn(Optional.empty());

        assertStatus(HttpStatus.NOT_FOUND, () -> service.relatorio(404));
    }

    private void loginWith(String email, String... permissions) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(email, null,
                java.util.Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList()));
    }

    private Caixa registerOf(int id, Funcionario owner) {
        Caixa c = openRegister(id);
        c.setResponsavel(owner);
        c.setStatus(StatusCaixa.ABERTO);
        return c;
    }

    @Test
    void withoutOpenClosePermissionTheReportOfSomeoneElsesRegisterIsForbidden() {
        Funcionario joao = employee(4, "João Victor", "joao@adega.com");
        when(registers.findById(7)).thenReturn(Optional.of(registerOf(7, joao)));
        when(registers.findById(5)).thenReturn(Optional.of(registerOf(5, junior)));
        loginWith("junior@adega.com", PermissaoCodigo.CAIXA_MOVIMENTAR, PermissaoCodigo.VENDAS_REGISTRAR);

        assertStatus(HttpStatus.FORBIDDEN, () -> service.relatorio(7));
        assertEquals(5, service.relatorio(5).caixa().id());
        verify(movements, never()).findDoCaixa(7);
    }

    @Test
    void withOpenClosePermissionAnyRegisterReportCanBeSeen() {
        Funcionario joao = employee(4, "João Victor", "joao@adega.com");
        when(registers.findById(7)).thenReturn(Optional.of(registerOf(7, joao)));
        loginWith("junior@adega.com", PermissaoCodigo.CAIXA_ABRIR_FECHAR);

        assertEquals(4, service.relatorio(7).caixa().idResponsavel());
    }

    private ResumoCaixa summary(int id, String cashReceived) {
        ResumoCaixa r = mock(ResumoCaixa.class);
        when(r.getIdCaixa()).thenReturn(id);
        when(r.getRecebimentosDinheiro()).thenReturn(new BigDecimal(cashReceived));
        return r;
    }

    @Test
    void listingPassesTheCombinedFiltersAndFillsTheSummaryOfEachRegister() {
        loginWith("junior@adega.com", PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        Funcionario joao = employee(4, "João Victor", "joao@adega.com");
        when(queries.findRegistersBefore(anyInt(), anyInt(), any(), any(), any(), any()))
                .thenReturn(List.of(registerOf(9, joao), registerOf(8, joao)));
        List<ResumoCaixa> summaries = List.of(summary(8, "80.00"), summary(9, "90.00"));
        when(registers.resumos(List.of(9, 8))).thenReturn(summaries);

        CursorPage<CaixaDTO> page = service.listar(null, 20, "fechado", LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 3), 4);

        verify(queries).findRegistersBefore(0, 20, StatusCaixa.FECHADO, LocalDateTime.of(2026, 12, 1, 0, 0),
                LocalDateTime.of(2026, 12, 4, 0, 0), 4);
        assertEquals(List.of(9, 8), page.content().stream().map(CaixaDTO::id).toList());
        // O resumo de cada linha vem do seu próprio caixa (a consulta em lote devolve fora de ordem).
        assertEquals(new BigDecimal("90.00"), page.content().get(0).recebimentosDinheiro());
        assertEquals(new BigDecimal("80.00"), page.content().get(1).recebimentosDinheiro());
        assertEquals(List.of(), page.content().get(0).pagamentos());
        assertFalse(page.hasNext());
    }

    // D-J: descontos das vendas CONCLUIDAS do caixa no relatório, no fechamento e na listagem.
    @Test
    void reportShowsTheDiscountsOfTheRegistersCompletedSales() {
        Caixa c = registerOf(5, junior);
        when(registers.findById(5)).thenReturn(Optional.of(c));
        when(registers.descontos(List.of(5))).thenReturn(List.of(
                new DescontosCaixa(5, new BigDecimal("12.50"), 3L)));

        CaixaDTO caixa = service.relatorio(5).caixa();

        assertEquals(new BigDecimal("12.50"), caixa.totalDescontos());
        assertEquals(3L, caixa.quantidadeVendasComDesconto());
    }

    @Test
    void registerWithoutDiscountsShowsZeroInTheReportAndClosing() {
        when(registers.findById(5)).thenReturn(Optional.of(registerOf(5, junior)));
        when(registers.descontos(any())).thenReturn(List.of());

        assertEquals(BigDecimal.ZERO, service.relatorio(5).caixa().totalDescontos());
        assertEquals(0L, service.relatorio(5).caixa().quantidadeVendasComDesconto());
        assertEquals(DescontosCaixa.zero(6), service.descontos(6));
    }

    @Test
    void listingFillsTheDiscountsOfThePageInOneQuery() {
        loginWith("junior@adega.com", PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        when(queries.findRegistersBefore(anyInt(), anyInt(), any(), any(), any(), any()))
                .thenReturn(List.of(registerOf(9, junior), registerOf(8, junior), registerOf(7, junior)));
        when(registers.descontos(List.of(9, 8, 7))).thenReturn(List.of(
                new DescontosCaixa(7, new BigDecimal("4.00"), 1L),
                new DescontosCaixa(9, new BigDecimal("10.00"), 2L)));

        List<CaixaDTO> rows = service.listar(null, 20, null, null, null, null).content();

        verify(registers, times(1)).descontos(any());
        assertEquals(new BigDecimal("10.00"), rows.get(0).totalDescontos());
        assertEquals(2L, rows.get(0).quantidadeVendasComDesconto());
        assertEquals(BigDecimal.ZERO, rows.get(1).totalDescontos());
        assertEquals(0L, rows.get(1).quantidadeVendasComDesconto());
        assertEquals(new BigDecimal("4.00"), rows.get(2).totalDescontos());
    }

    @Test
    void openRegistersAndANewRegisterDoNotCarryDiscounts() {
        CaixaDTO dto = CaixaDTO.de(registerOf(5, junior));

        assertNull(dto.totalDescontos());
        assertNull(dto.quantidadeVendasComDesconto());
    }

    @Test
    void listingPaginatesWithACursorTiedToTheFilters() {
        loginWith("junior@adega.com", PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        when(queries.findRegistersBefore(eq(0), anyInt(), any(), any(), any(), any()))
                .thenReturn(List.of(registerOf(9, junior), registerOf(8, junior), registerOf(6, junior)));
        when(registers.resumos(any())).thenReturn(List.of());

        CursorPage<CaixaDTO> first = service.listar(null, 2, null, null, null, null);

        assertTrue(first.hasNext());
        assertEquals(List.of(9, 8), first.content().stream().map(CaixaDTO::id).toList());
        verify(registers).resumos(List.of(9, 8));
        service.listar(first.nextCursor(), 2, null, null, null, null);
        verify(queries).findRegistersBefore(8, 2, null, null, null, null);
        assertThrows(IllegalArgumentException.class, () -> service.listar(first.nextCursor(), 2, "ABERTO", null, null, null));
    }

    @Test
    void withoutOpenClosePermissionTheListingOnlyShowsTheUsersOwnRegisters() {
        employee(4, "João Victor", "joao@adega.com");
        loginWith("junior@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(queries.findRegistersBefore(anyInt(), anyInt(), any(), any(), any(), any())).thenReturn(List.of());

        service.listar(null, 20, null, null, null, null);
        service.listar(null, 20, null, null, null, 3);

        verify(queries, times(2)).findRegistersBefore(0, 20, null, null, null, 3);
        assertStatus(HttpStatus.FORBIDDEN, () -> service.listar(null, 20, null, null, null, 4));
        verify(registers, never()).resumos(any());
        verify(registers, never()).descontos(any());
    }

    @Test
    void listingRejectsInvalidParameters() {
        loginWith("junior@adega.com", PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        LocalDate d = LocalDate.of(2026, 12, 3);

        assertThrows(IllegalArgumentException.class, () -> service.listar(null, 0, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.listar(null, 101, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.listar(null, 20, "PENDENTE", null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.listar(null, 20, null, d, d.minusDays(1), null));
        assertThrows(IllegalArgumentException.class, () -> service.listar(null, 20, null, null, LocalDate.MAX, null));
        assertThrows(IllegalArgumentException.class, () -> service.listar(null, 20, null, null, null, 0));
        verify(queries, never()).findRegistersBefore(anyInt(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void cashRefundOfAPartialReturnKeepsTheReturnId() {
        Caixa c = registerOf(5, junior);
        when(registers.calcularValorEsperado(5)).thenReturn(new BigDecimal("100.00"));

        MovimentoCaixa m = service.registrarDevolucaoDinheiro(c, 42, 77, new BigDecimal("30"), "troca", junior);

        assertEquals(TipoMovimentoCaixa.DEVOLUCAO_DINHEIRO, m.getTipo());
        assertEquals(42, m.getIdEvento());
        assertEquals(77, m.getIdDevolucao());
        assertNull(service.registrarDevolucaoDinheiro(c, 42, new BigDecimal("1"), "total", junior).getIdDevolucao());
    }

    // 016/D-V: o esperado vem só da view (que já soma o fiado em dinheiro); o back não soma de novo.
    @Test
    void closingUsesTheViewsExpectedOnceWithOrWithoutFiadoReceipts() {
        Caixa c = openRegister(5);
        when(registers.findParaFechar(5)).thenReturn(Optional.of(c));
        // fundo 100 + vendas em dinheiro 200 + fiado em dinheiro 30 = 330 (calculado pela view).
        when(registers.calcularValorEsperado(5)).thenReturn(new BigDecimal("330.00"));

        Caixa fechado = service.fechar(5, new FecharCaixaDTO(new BigDecimal("330.00"), null));

        assertEquals(new BigDecimal("330.00"), fechado.getValorEsperado());
        assertEquals(0, BigDecimal.ZERO.compareTo(fechado.getDiferenca()));
        verify(registers, never()).resumo(anyInt());
        verify(registers, never()).resumos(any());

        // Caixa sem recebimento: mesma regra de antes (esperado da view, diferença = contado - esperado).
        Caixa semFiado = openRegister(6);
        when(registers.findParaFechar(6)).thenReturn(Optional.of(semFiado));
        when(registers.calcularValorEsperado(6)).thenReturn(new BigDecimal("300.00"));
        assertEquals(new BigDecimal("-5.00"),
                service.fechar(6, new FecharCaixaDTO(new BigDecimal("295.00"), null)).getDiferenca());
    }

    @Test
    void reportAndListingExposeTheFiadoReceiptsNextToTheSaleFields() {
        loginWith("junior@adega.com", PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        Caixa c = registerOf(5, junior);
        when(registers.findById(5)).thenReturn(Optional.of(c));
        ResumoCaixa r = summary(5, "100.00");
        when(r.getRecebimentosFiadoDinheiro()).thenReturn(new BigDecimal("30.00"));
        when(r.getRecebimentosFiadoEletronicos()).thenReturn(new BigDecimal("20.00"));
        when(registers.resumo(5)).thenReturn(Optional.of(r));

        CaixaDTO caixa = service.relatorio(5).caixa();
        assertEquals(new BigDecimal("100.00"), caixa.recebimentosDinheiro());
        assertEquals(new BigDecimal("30.00"), caixa.recebimentosFiadoDinheiro());
        assertEquals(new BigDecimal("20.00"), caixa.recebimentosFiadoEletronicos());

        when(queries.findRegistersBefore(anyInt(), anyInt(), any(), any(), any(), any())).thenReturn(List.of(c));
        when(registers.resumos(List.of(5))).thenReturn(List.of(r));
        CaixaDTO row = service.listar(null, 20, null, null, null, null).content().get(0);
        assertEquals(new BigDecimal("30.00"), row.recebimentosFiadoDinheiro());
        assertEquals(new BigDecimal("20.00"), row.recebimentosFiadoEletronicos());

        // Abertura e /caixas/abertos continuam sem resumo.
        assertNull(CaixaDTO.de(c).recebimentosFiadoDinheiro());
    }
}
