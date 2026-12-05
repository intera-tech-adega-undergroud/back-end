package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.PagamentoFiadoDTO;
import com.intera.adegaunderground.dto.RecebimentoFiadoDTO;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.entity.Evento;
import com.intera.adegaunderground.entity.EventoPagamento;
import com.intera.adegaunderground.entity.FormaPagamento;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.StatusCaixa;
import com.intera.adegaunderground.entity.StatusVenda;
import com.intera.adegaunderground.entity.TipoEvento;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.EventoRepository;
import com.intera.adegaunderground.repository.FormaPagamentoRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/** D-T: pagamento de fiado vira evento RECEBIMENTO no caixa, com a forma em evento_pagamento. */
class FiadoPaymentTest {
    private ClienteRepository clients;
    private CaixaRepository registers;
    private FormaPagamentoRepository forms;
    private EventoRepository events;
    private EventoPagamentoRepository payments;
    private FuncionarioRepository employees;
    private RecebimentoFiadoService service;
    private Funcionario joao;
    private Cliente client;

    @BeforeEach
    void setUp() {
        clients = mock(ClienteRepository.class);
        registers = mock(CaixaRepository.class);
        forms = mock(FormaPagamentoRepository.class);
        events = mock(EventoRepository.class);
        payments = mock(EventoPagamentoRepository.class);
        employees = mock(FuncionarioRepository.class);
        service = new RecebimentoFiadoService(clients, registers, forms, events, payments, employees);

        joao = new Funcionario();
        joao.setIdFuncionario(4);
        joao.setNomeUsuario("João Victor");
        joao.setEmail("joao@adega.com");
        when(employees.findByEmail("joao@adega.com")).thenReturn(Optional.of(joao));
        loginWith();

        client = new Cliente();
        client.setIdCliente(1);
        client.setNome("Carlos");
        client.setSaldoDevedor(new BigDecimal("100.00"));
        when(clients.findParaMovimentar(1)).thenReturn(Optional.of(client));
        when(clients.findParaMovimentar(999)).thenReturn(Optional.empty());

        form(1, "DINHEIRO", "Dinheiro", true, false);
        form(2, "PIX", "Pix", false, false);
        form(4, "CREDITO", "Cartão de Crédito", false, false);
        form(5, "FIADO", "Fiado", false, true);

        when(events.save(any(Evento.class))).thenAnswer(i -> {
            Evento e = i.getArgument(0);
            e.setIdEvento(500);
            return e;
        });
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static void loginWith(String... permissions) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "joao@adega.com", null, Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList()));
    }

    private void form(int id, String code, String description, boolean cash, boolean credit) {
        FormaPagamento f = new FormaPagamento();
        f.setIdFormaPagamento(id);
        f.setCodigo(code);
        f.setDescricao(description);
        f.setEhDinheiro(cash);
        f.setGeraSaldoDevedor(credit);
        when(forms.findByCodigoAndAtivoTrue(code)).thenReturn(Optional.of(f));
    }

    private Caixa register(int id, int owner, StatusCaixa status) {
        Funcionario responsible = new Funcionario();
        responsible.setIdFuncionario(owner);
        Caixa c = new Caixa();
        c.setIdCaixa(id);
        c.setResponsavel(responsible);
        c.setStatus(status);
        when(registers.findParaVenda(id)).thenReturn(Optional.of(c));
        return c;
    }

    private static PagamentoFiadoDTO pay(Integer idCliente, String value, String form, Integer idCaixa, String note) {
        return new PagamentoFiadoDTO(idCliente, new BigDecimal(value), form, idCaixa, note);
    }

    private void nothingWasWritten() {
        verify(clients, never()).save(any());
        verify(events, never()).save(any());
        verify(payments, never()).save(any());
    }

    @Test
    void paymentInTheUsersOpenRegisterRecordsAReceiptAndLowersTheDebt() {
        Caixa caixa = register(7, 4, StatusCaixa.ABERTO);
        when(registers.idsAbertosDoResponsavel(4)).thenReturn(List.of(7));

        RecebimentoFiadoDTO dto = service.registrar(pay(1, "30.5", "DINHEIRO", null, "  pagou parte  "));

        InOrder locks = inOrder(registers, clients);
        locks.verify(registers).findParaVenda(7);
        locks.verify(clients).findParaMovimentar(1);
        assertEquals(0, new BigDecimal("69.50").compareTo(client.getSaldoDevedor()));
        verify(clients).save(client);

        ArgumentCaptor<Evento> event = ArgumentCaptor.forClass(Evento.class);
        verify(events).save(event.capture());
        Evento e = event.getValue();
        assertEquals(TipoEvento.RECEBIMENTO, e.getTipo());
        assertSame(client, e.getCliente());
        assertSame(caixa, e.getCaixa());
        assertSame(joao, e.getFuncionario());
        assertSame(joao, e.getExecutor());
        assertEquals(new BigDecimal("30.50"), e.getTotal());
        assertEquals(new BigDecimal("30.50"), e.getSubtotal());
        assertEquals(0, BigDecimal.ZERO.compareTo(e.getDescontoValor()));
        assertNull(e.getDescontoTipo());
        assertEquals(StatusVenda.CONCLUIDA, e.getStatus());
        assertEquals("pagou parte", e.getDescricao());
        assertEquals("Dinheiro", e.getFormaPagamento());
        assertTrue(e.getPago());

        ArgumentCaptor<EventoPagamento> payment = ArgumentCaptor.forClass(EventoPagamento.class);
        verify(payments).save(payment.capture());
        assertSame(e, payment.getValue().getEvento());
        assertEquals("DINHEIRO", payment.getValue().getFormaPagamento().getCodigo());
        assertEquals(new BigDecimal("30.50"), payment.getValue().getValorRecebido());
        assertEquals(new BigDecimal("30.50"), payment.getValue().getValorAplicado());
        assertEquals(0, BigDecimal.ZERO.compareTo(payment.getValue().getTroco()));

        assertEquals(500, dto.idRecebimento());
        assertEquals(1, dto.idCliente());
        assertEquals("Carlos", dto.cliente());
        assertEquals(new BigDecimal("30.50"), dto.valor());
        assertEquals("DINHEIRO", dto.formaPagamento());
        assertEquals("Dinheiro", dto.formaPagamentoDescricao());
        assertEquals(7, dto.idCaixa());
        assertEquals(4, dto.idFuncionario());
        assertEquals("João Victor", dto.funcionario());
        assertEquals("pagou parte", dto.observacao());
        assertNotNull(dto.dataHora());
        assertEquals(0, new BigDecimal("100.00").compareTo(dto.saldoAnterior()));
        assertEquals(0, new BigDecimal("69.50").compareTo(dto.saldoDevedor()));
    }

    @Test
    void payingTheWholeDebtZeroesItAndTheOldFrontLabelsAreAccepted() {
        register(7, 4, StatusCaixa.ABERTO);
        when(registers.idsAbertosDoResponsavel(4)).thenReturn(List.of(7));

        RecebimentoFiadoDTO dto = service.registrar(pay(1, "100.00", "Cartão de Crédito", null, " "));

        assertEquals(0, BigDecimal.ZERO.compareTo(client.getSaldoDevedor()));
        assertEquals("CREDITO", dto.formaPagamento());
        assertNull(dto.observacao());
    }

    @Test
    void anotherUsersRegisterNeedsTheRegisterPermission() {
        register(8, 9, StatusCaixa.ABERTO);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.registrar(pay(1, "10", "PIX", 8, null)));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        nothingWasWritten();
        verify(clients, never()).findParaMovimentar(anyInt());

        loginWith(PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        RecebimentoFiadoDTO dto = service.registrar(pay(1, "10", "PIX", 8, null));
        assertEquals(8, dto.idCaixa());
        verify(registers, never()).idsAbertosDoResponsavel(anyInt());
    }

    @Test
    void anOpenRegisterIsRequiredForAnyForm() {
        when(registers.idsAbertosDoResponsavel(4)).thenReturn(List.of());
        for (String form : List.of("DINHEIRO", "PIX", "DEBITO", "CREDITO")) {
            form(3, "DEBITO", "Cartão de Débito", false, false);
            ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                    () -> service.registrar(pay(1, "10", form, null, null)));
            assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        }

        register(7, 4, StatusCaixa.FECHADO);
        ResponseStatusException closed = assertThrows(ResponseStatusException.class,
                () -> service.registrar(pay(1, "10", "PIX", 7, null)));
        assertEquals(HttpStatus.CONFLICT, closed.getStatusCode());

        when(registers.findParaVenda(77)).thenReturn(Optional.empty());
        ResponseStatusException missing = assertThrows(ResponseStatusException.class,
                () -> service.registrar(pay(1, "10", "PIX", 77, null)));
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
        nothingWasWritten();
    }

    @Test
    void invalidFormsAndAmountsAreRejectedWithoutChangingTheDebt() {
        register(7, 4, StatusCaixa.ABERTO);
        when(registers.idsAbertosDoResponsavel(4)).thenReturn(List.of(7));

        for (PagamentoFiadoDTO dto : List.of(
                pay(1, "10", "FIADO", null, null),       // fiado pago em fiado
                pay(1, "10", "Fiado", null, null),
                pay(1, "10", "CHEQUE", null, null),      // forma desconhecida
                pay(1, "100.01", "PIX", null, null),     // maior que a dívida
                pay(1, "0", "PIX", null, null),
                pay(1, "-5", "PIX", null, null))) {
            assertThrows(IllegalArgumentException.class, () -> service.registrar(dto));
        }
        client.setSaldoDevedor(null);                    // sem dívida
        assertThrows(IllegalArgumentException.class, () -> service.registrar(pay(1, "1", "PIX", null, null)));
        nothingWasWritten();
    }

    @Test
    void unknownClientIsNotFound() {
        register(7, 4, StatusCaixa.ABERTO);
        when(registers.idsAbertosDoResponsavel(4)).thenReturn(List.of(7));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.registrar(pay(999, "1", "PIX", null, null)));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        nothingWasWritten();
    }

    @Test
    void withoutALoggedUserItIsForbidden() {
        SecurityContextHolder.clearContext();
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.registrar(pay(1, "1", "PIX", null, null)));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        nothingWasWritten();
    }

    // ---- D-W: estorno de recebimento ----

    private Evento receipt(int id, TipoEvento type, StatusVenda status, Integer idCaixa) {
        Evento e = new Evento();
        e.setIdEvento(id);
        e.setTipo(type);
        e.setStatus(status);
        e.setCliente(client);
        e.setFuncionario(joao);
        e.setTotal(new BigDecimal("30.00"));
        e.setDescricao("pagou parte");
        e.setFormaPagamento("Dinheiro");
        if (idCaixa != null) {
            org.springframework.test.util.ReflectionTestUtils.setField(e, "idCaixa", idCaixa);
        }
        when(events.findParaCancelar(id)).thenReturn(Optional.of(e));
        return e;
    }

    private static com.intera.adegaunderground.dto.CancelarRecebimentoDTO reason(String motivo) {
        return new com.intera.adegaunderground.dto.CancelarRecebimentoDTO(motivo);
    }

    @Test
    void cancellingAReceiptMarksItCancelledAndGivesTheDebtBack() {
        Funcionario junior = new Funcionario();
        junior.setIdFuncionario(3);
        junior.setNomeUsuario("Junior");
        junior.setEmail("junior@adega.com");
        when(employees.findByEmail("junior@adega.com")).thenReturn(Optional.of(junior));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("junior@adega.com", null, List.of()));
        client.setSaldoDevedor(new BigDecimal("70.00"));
        Evento e = receipt(500, TipoEvento.RECEBIMENTO, StatusVenda.CONCLUIDA, 7);
        register(7, 4, StatusCaixa.ABERTO);
        EventoPagamento cash = new EventoPagamento();
        FormaPagamento dinheiro = forms.findByCodigoAndAtivoTrue("DINHEIRO").orElseThrow();
        cash.setFormaPagamento(dinheiro);
        when(payments.findDivisaoDaVenda(500)).thenReturn(List.of(cash));

        RecebimentoFiadoDTO dto = service.cancelar(500, reason("  valor errado  "));

        InOrder locks = inOrder(events, registers, clients);
        locks.verify(events).findParaCancelar(500);
        locks.verify(registers).findParaVenda(7);
        locks.verify(clients).findParaMovimentar(1);
        assertEquals(0, new BigDecimal("100.00").compareTo(client.getSaldoDevedor()));
        verify(clients).save(client);
        assertEquals(StatusVenda.CANCELADA, e.getStatus());
        assertNotNull(e.getCanceladoEm());
        assertSame(junior, e.getFuncionarioCancelamento());
        assertEquals("valor errado", e.getMotivoCancelamento());
        verify(events).save(e);
        verify(payments, never()).save(any());

        assertEquals(500, dto.idRecebimento());
        assertEquals("CANCELADA", dto.status());
        assertEquals(new BigDecimal("30.00"), dto.valor());
        assertEquals("DINHEIRO", dto.formaPagamento());
        assertEquals(4, dto.idFuncionario());
        assertEquals(3, dto.idFuncionarioCancelamento());
        assertEquals("Junior", dto.funcionarioCancelamento());
        assertEquals("valor errado", dto.motivoCancelamento());
        assertEquals(0, new BigDecimal("70.00").compareTo(dto.saldoAnterior()));
        assertEquals(0, new BigDecimal("100.00").compareTo(dto.saldoDevedor()));
    }

    @Test
    void onlyCompletedReceiptsInAnOpenRegisterCanBeCancelled() {
        receipt(501, TipoEvento.VENDA, StatusVenda.CONCLUIDA, 7);
        assertThrows(IllegalArgumentException.class, () -> service.cancelar(501, reason("x")));

        receipt(502, TipoEvento.RECEBIMENTO, StatusVenda.CANCELADA, 7);
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> service.cancelar(502, reason("x"))).getStatusCode());

        receipt(503, TipoEvento.RECEBIMENTO, StatusVenda.CONCLUIDA, 8);
        register(8, 4, StatusCaixa.FECHADO);
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> service.cancelar(503, reason("x"))).getStatusCode());

        receipt(504, TipoEvento.RECEBIMENTO, StatusVenda.CONCLUIDA, null);   // registro antigo sem caixa
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> service.cancelar(504, reason("x"))).getStatusCode());

        when(events.findParaCancelar(999)).thenReturn(Optional.empty());
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> service.cancelar(999, reason("x"))).getStatusCode());

        receipt(505, TipoEvento.RECEBIMENTO, StatusVenda.CONCLUIDA, 7);
        register(7, 4, StatusCaixa.ABERTO);
        assertThrows(IllegalArgumentException.class, () -> service.cancelar(505, reason("   ")));

        verify(clients, never()).findParaMovimentar(anyInt());
        verify(clients, never()).save(any());
        verify(events, never()).save(any());
    }

    @Test
    void anyUserCanCancelEvenInSomeoneElsesRegister() {
        // O recebimento é do João (4), no caixa do funcionário 9; o João cancela sem caixa_abrir_fechar.
        receipt(506, TipoEvento.RECEBIMENTO, StatusVenda.CONCLUIDA, 9);
        register(9, 9, StatusCaixa.ABERTO);
        when(payments.findDivisaoDaVenda(506)).thenReturn(List.of());

        RecebimentoFiadoDTO dto = service.cancelar(506, reason("cliente errado"));
        assertEquals("CANCELADA", dto.status());
        assertEquals("Dinheiro", dto.formaPagamentoDescricao());
    }
}
