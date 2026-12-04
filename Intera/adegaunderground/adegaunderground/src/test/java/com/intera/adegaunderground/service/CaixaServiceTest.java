package com.intera.adegaunderground.service;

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
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.MovimentoCaixaRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CaixaServiceTest {
    private CaixaRepository registers;
    private FuncionarioRepository employees;
    private EventoPagamentoRepository payments;
    private MovimentoCaixaRepository movements;
    private CaixaService service;
    private Funcionario junior;

    @BeforeEach
    void setUp() {
        registers = mock(CaixaRepository.class);
        employees = mock(FuncionarioRepository.class);
        payments = mock(EventoPagamentoRepository.class);
        movements = mock(MovimentoCaixaRepository.class);
        when(movements.save(any(MovimentoCaixa.class))).thenAnswer(i -> i.getArgument(0));
        service = new CaixaService(registers, employees, payments, movements);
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
}
