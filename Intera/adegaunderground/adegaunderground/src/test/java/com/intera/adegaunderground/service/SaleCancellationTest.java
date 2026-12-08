package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.CancelarVendaDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Cancelamento total: devolução de estoque, de ml e de dinheiro. */
class SaleCancellationTest {
    EventoRepository events;
    EventoPagamentoRepository payments;
    MovimentoEstoqueRepository stockLedger;
    MovimentoVolumeRepository volumeLedger;
    ProdutoRepository products;
    UnidadeBebidaRepository bottles;
    FuncionarioRepository employees;
    MovimentacaoEstoqueService ledgerWriter;
    CaixaService registers;
    EntityManager em;
    DevolucaoRepository returns;
    ClienteRepository clients;
    CancelamentoVendaService service;
    Funcionario junior;
    Evento sale;
    Caixa register;

    @BeforeEach
    void setUp() {
        events = mock(EventoRepository.class);
        payments = mock(EventoPagamentoRepository.class);
        stockLedger = mock(MovimentoEstoqueRepository.class);
        volumeLedger = mock(MovimentoVolumeRepository.class);
        products = mock(ProdutoRepository.class);
        bottles = mock(UnidadeBebidaRepository.class);
        employees = mock(FuncionarioRepository.class);
        ledgerWriter = mock(MovimentacaoEstoqueService.class);
        registers = mock(CaixaService.class);
        em = mock(EntityManager.class);
        returns = mock(DevolucaoRepository.class);
        clients = mock(ClienteRepository.class);
        when(clients.save(any(Cliente.class))).thenAnswer(i -> i.getArgument(0));
        service = new CancelamentoVendaService(events, payments, stockLedger, volumeLedger, products, bottles,
                employees, ledgerWriter, registers, returns, new SaldoDevedorService(em, clients), em);

        junior = new Funcionario();
        junior.setIdFuncionario(3);
        junior.setNomeUsuario("Junior");
        when(employees.findByEmail("junior@adega.com")).thenReturn(Optional.of(junior));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("junior@adega.com", null, List.of()));

        sale = new Evento();
        sale.setIdEvento(10);
        sale.setTipo(TipoEvento.VENDA);
        sale.setStatus(StatusVenda.CONCLUIDA);
        when(events.findParaCancelar(10)).thenReturn(Optional.of(sale));
        when(events.save(any(Evento.class))).thenAnswer(i -> i.getArgument(0));

        register = new Caixa();
        register.setIdCaixa(5);
        when(registers.travarParaDevolucao(5)).thenReturn(register);
        when(stockLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of());
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of());
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    static EventoPagamento payment(String code, boolean cash, boolean credit, String applied) {
        FormaPagamento f = new FormaPagamento();
        f.setCodigo(code);
        f.setEhDinheiro(cash);
        f.setGeraSaldoDevedor(credit);
        EventoPagamento p = new EventoPagamento();
        p.setFormaPagamento(f);
        p.setValorAplicado(new BigDecimal(applied));
        p.setValorRecebido(new BigDecimal(applied));
        return p;
    }

    static MovimentoEstoque stockRow(int id, int product, TipoMovimentoEstoque type, int delta) {
        MovimentoEstoque m = new MovimentoEstoque();
        ReflectionTestUtils.setField(m, "id", id);
        m.setIdProduto(product);
        m.setTipo(type);
        m.setQuantidadeDelta(delta);
        m.setIdEvento(10);
        return m;
    }

    static MovimentoVolume volumeRow(int id, int bottle, TipoMovimentoVolume type, int ml, Integer soldProduct) {
        MovimentoVolume m = new MovimentoVolume();
        ReflectionTestUtils.setField(m, "id", id);
        m.setIdUnidadeBebida(bottle);
        m.setTipo(type);
        m.setMlDelta(ml);
        m.setIdProdutoVendido(soldProduct);
        m.setIdEvento(10);
        return m;
    }

    Produto product(int id, int qty) {
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setQtdUnidade(qty);
        when(products.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    UnidadeBebida bottle(int id, int ml, StatusBebida status) {
        UnidadeBebida u = new UnidadeBebida();
        u.setIdUnidadeBebida(id);
        u.setMlAtual(ml);
        u.setStatus(status);
        when(em.find(UnidadeBebida.class, id, LockModeType.PESSIMISTIC_WRITE)).thenReturn(u);
        return u;
    }

    void assertStatus(HttpStatus expected, org.junit.jupiter.api.function.Executable action) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, action).getStatusCode());
    }

    @Test
    void totalCancellationReturnsStockMlAndOnlyTheCashPart() {
        when(payments.findDivisaoDaVenda(10)).thenReturn(List.of(
                payment("DINHEIRO", true, false, "30.00"), payment("PIX", false, false, "20.00")));
        when(stockLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                stockRow(1, 7, TipoMovimentoEstoque.VENDA, -2),
                stockRow(2, 9, TipoMovimentoEstoque.ABERTURA_GARRAFA, -1),
                stockRow(3, 7, TipoMovimentoEstoque.VENDA, -1)));
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                volumeRow(4, 50, TipoMovimentoVolume.ABERTURA, 0, null),
                volumeRow(5, 50, TipoMovimentoVolume.VENDA, -100, 12)));
        Produto beer = product(7, -1);
        UnidadeBebida whisky = bottle(50, 0, StatusBebida.ESGOTADA);

        Evento cancelled = service.cancelarTotal(10, new CancelarVendaDTO("  cliente desistiu ", 5));

        // Estoque: as duas baixas do produto 7 voltam juntas (+3); a abertura de garrafa não é desfeita.
        assertEquals(2, beer.getQtdUnidade());
        verify(em).refresh(beer, LockModeType.PESSIMISTIC_WRITE);
        verify(ledgerWriter).registrarEstoque(beer, TipoMovimentoEstoque.CANCELAMENTO, 3, -1, 10, 3);
        verify(products, never()).findById(9);
        // ml volta para a mesma garrafa, que reabre.
        assertEquals(100, whisky.getMlAtual());
        assertEquals(StatusBebida.ABERTO, whisky.getStatus());
        assertNull(whisky.getEsgotadaEm());
        verify(ledgerWriter).registrarVolume(whisky, TipoMovimentoVolume.CANCELAMENTO, 100, 0, 12, 10, 3);
        // Dinheiro: só a parte em dinheiro sai da gaveta; o PIX é estornado fora do caixa.
        verify(registers).registrarDevolucaoDinheiro(register, 10, new BigDecimal("30.00"), "cliente desistiu", junior);
        assertEquals(StatusVenda.CANCELADA, cancelled.getStatus());
        assertEquals("cliente desistiu", cancelled.getMotivoCancelamento());
        assertSame(junior, cancelled.getFuncionarioCancelamento());
        assertNotNull(cancelled.getCanceladoEm());
    }

    @Test
    void totalCancellationOfADrinkSaleGivesBackTheMlOfEachIngredientAndTheUnits() {
        // Etapa 3: 2 Copões (11) = 80 ml de vodka (30 da garrafa 50, que esgotou, e 50 da 51, aberta na venda),
        // 200 ml de energético (garrafa 60) e 2 gelos (9). O cancelamento reverte pelo livro, sem olhar a categoria.
        when(payments.findDivisaoDaVenda(10)).thenReturn(List.of(payment("PIX", false, false, "40.00")));
        when(stockLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                stockRow(1, 4, TipoMovimentoEstoque.ABERTURA_GARRAFA, -1),
                stockRow(2, 9, TipoMovimentoEstoque.VENDA, -2)));
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                volumeRow(3, 50, TipoMovimentoVolume.VENDA, -30, 11),
                volumeRow(4, 51, TipoMovimentoVolume.ABERTURA, 0, null),
                volumeRow(5, 51, TipoMovimentoVolume.VENDA, -50, 11),
                volumeRow(6, 60, TipoMovimentoVolume.VENDA, -200, 11)));
        Produto ice = product(9, 8);
        UnidadeBebida vodka1 = bottle(50, 0, StatusBebida.ESGOTADA);
        UnidadeBebida vodka2 = bottle(51, 950, StatusBebida.ABERTO);
        UnidadeBebida energy = bottle(60, 1800, StatusBebida.ABERTO);

        service.cancelarTotal(10, new CancelarVendaDTO("cliente desistiu", null));

        assertEquals(30, vodka1.getMlAtual());
        assertEquals(StatusBebida.ABERTO, vodka1.getStatus());
        assertEquals(1000, vodka2.getMlAtual());
        assertEquals(2000, energy.getMlAtual());
        verify(ledgerWriter).registrarVolume(vodka1, TipoMovimentoVolume.CANCELAMENTO, 30, 0, 11, 10, 3);
        verify(ledgerWriter).registrarVolume(vodka2, TipoMovimentoVolume.CANCELAMENTO, 50, 950, 11, 10, 3);
        verify(ledgerWriter).registrarVolume(energy, TipoMovimentoVolume.CANCELAMENTO, 200, 1800, 11, 10, 3);
        verify(ledgerWriter, times(3)).registrarVolume(any(), any(), anyInt(), anyInt(), any(), any(), any());
        // Unidades: os gelos voltam; a abertura da garrafa de vodka não é desfeita (garrafa continua aberta).
        assertEquals(10, ice.getQtdUnidade());
        verify(ledgerWriter).registrarEstoque(ice, TipoMovimentoEstoque.CANCELAMENTO, 2, 8, 10, 3);
        verify(ledgerWriter, times(1)).registrarEstoque(any(), any(), anyInt(), anyInt(), any(), any());
        verify(products, never()).findById(4);
        verify(products, never()).findById(11);
        assertEquals(StatusVenda.CANCELADA, sale.getStatus());
    }

    @Test
    void saleWithoutCashDoesNotNeedARegister() {
        when(payments.findDivisaoDaVenda(10)).thenReturn(List.of(payment("PIX", false, false, "20.00")));
        when(stockLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(stockRow(1, 7, TipoMovimentoEstoque.VENDA, -1)));
        product(7, 0);

        service.cancelarTotal(10, new CancelarVendaDTO("erro de digitação", null));

        verify(registers, never()).travarParaDevolucao(any());
        verify(registers, never()).registrarDevolucaoDinheiro(any(), any(), any(), any(), any());
        assertEquals(StatusVenda.CANCELADA, sale.getStatus());
    }

    @Test
    void cashRefundRequiresTheRegisterItComesFrom() {
        when(payments.findDivisaoDaVenda(10)).thenReturn(List.of(payment("DINHEIRO", true, false, "10.00")));
        when(stockLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(stockRow(1, 7, TipoMovimentoEstoque.VENDA, -1)));

        assertThrows(IllegalArgumentException.class,
                () -> service.cancelarTotal(10, new CancelarVendaDTO("x", null)));
        assertEquals(StatusVenda.CONCLUIDA, sale.getStatus());
    }

    @Test
    void alreadyCancelledSaleIsRejectedWithoutTouchingAnything() {
        sale.setStatus(StatusVenda.CANCELADA);

        assertStatus(HttpStatus.CONFLICT, () -> service.cancelarTotal(10, new CancelarVendaDTO("x", 5)));
        verifyNoInteractions(registers, ledgerWriter, products);
    }

    @Test
    void saleWithPartialReturnCannotBeCancelledWhole() {
        when(returns.existsByIdEvento(10)).thenReturn(true);
        when(payments.findDivisaoDaVenda(10)).thenReturn(List.of(payment("DINHEIRO", true, false, "10.00")));

        assertStatus(HttpStatus.CONFLICT, () -> service.cancelarTotal(10, new CancelarVendaDTO("x", 5)));
        verify(registers, never()).registrarDevolucaoDinheiro(any(), any(), any(), any(), any());
        verifyNoInteractions(ledgerWriter);
        assertEquals(StatusVenda.CONCLUIDA, sale.getStatus());
    }

    /** Venda de R$ 50: R$ 10 em dinheiro e R$ 40 em fiado, para um cliente com o saldo devedor informado. */
    private Cliente creditSale(String debt) {
        when(payments.findDivisaoDaVenda(10)).thenReturn(List.of(
                payment("DINHEIRO", true, false, "10.00"), payment("FIADO", false, true, "40.00")));
        when(stockLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(stockRow(1, 7, TipoMovimentoEstoque.VENDA, -1)));
        product(7, 0);
        Cliente carlos = new Cliente();
        carlos.setIdCliente(2);
        carlos.setSaldoDevedor(new BigDecimal(debt));
        sale.setCliente(carlos);
        when(em.find(Cliente.class, 2, LockModeType.PESSIMISTIC_WRITE)).thenReturn(carlos);
        return carlos;
    }

    @Test
    void creditSaleCancellationLowersTheDebtByExactlyTheCreditPart() {
        Cliente carlos = creditSale("100.00");

        service.cancelarTotal(10, new CancelarVendaDTO("cliente desistiu", 5));

        assertEquals(new BigDecimal("60.00"), carlos.getSaldoDevedor());
        // Só a parte em dinheiro sai da gaveta; o fiado não passa pelo caixa.
        verify(registers).registrarDevolucaoDinheiro(register, 10, new BigDecimal("10.00"), "cliente desistiu", junior);
        assertEquals(StatusVenda.CANCELADA, sale.getStatus());
    }

    @Test
    void creditSaleCancellationIsAllowedWhenTheDebtEqualsTheCreditPart() {
        Cliente carlos = creditSale("40.00");

        service.cancelarTotal(10, new CancelarVendaDTO("x", 5));

        assertEquals(new BigDecimal("0.00"), carlos.getSaldoDevedor());
        assertEquals(StatusVenda.CANCELADA, sale.getStatus());
    }

    @Test
    void creditSaleCancellationIsRejectedWhenPartOfTheCreditWasAlreadyPaid() {
        Cliente carlos = creditSale("30.00");

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.cancelarTotal(10, new CancelarVendaDTO("x", 5)));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains("R$ 30.00") && e.getReason().contains("R$ 40.00")
                && e.getReason().contains("já foi paga"), e.getReason());
        assertEquals(new BigDecimal("30.00"), carlos.getSaldoDevedor());
        assertEquals(StatusVenda.CONCLUIDA, sale.getStatus());
        verify(clients, never()).save(any());
    }

    @Test
    void creditSaleWithoutCustomerCannotBeCancelled() {
        creditSale("100.00");
        sale.setCliente(null);

        assertStatus(HttpStatus.CONFLICT, () -> service.cancelarTotal(10, new CancelarVendaDTO("x", 5)));
        verify(registers, never()).registrarDevolucaoDinheiro(any(), any(), any(), any(), any());
        verifyNoInteractions(ledgerWriter);
    }

    @Test
    void legacySaleWithoutLedgerOrPaymentsIsNotCancelledBySystem() {
        when(payments.findDivisaoDaVenda(10)).thenReturn(List.of());
        assertStatus(HttpStatus.CONFLICT, () -> service.cancelarTotal(10, new CancelarVendaDTO("x", 5)));

        when(payments.findDivisaoDaVenda(10)).thenReturn(List.of(payment("PIX", false, false, "5.00")));
        assertStatus(HttpStatus.CONFLICT, () -> service.cancelarTotal(10, new CancelarVendaDTO("x", 5)));
        verifyNoInteractions(ledgerWriter);
    }

    @Test
    void unknownSaleOrNonSaleEventIsNotFound() {
        when(events.findParaCancelar(99)).thenReturn(Optional.empty());
        Evento loss = new Evento();
        loss.setIdEvento(11);
        loss.setTipo(TipoEvento.PERDA);
        when(events.findParaCancelar(11)).thenReturn(Optional.of(loss));

        assertStatus(HttpStatus.NOT_FOUND, () -> service.cancelarTotal(99, new CancelarVendaDTO("x", 5)));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.cancelarTotal(11, new CancelarVendaDTO("x", 5)));

        // D-T: recebimento de fiado não é venda; o cancelamento não o toca.
        Evento receipt = new Evento();
        receipt.setIdEvento(12);
        receipt.setTipo(TipoEvento.RECEBIMENTO);
        when(events.findParaCancelar(12)).thenReturn(Optional.of(receipt));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.cancelarTotal(12, new CancelarVendaDTO("x", 5)));
        verifyNoInteractions(ledgerWriter);
        org.junit.jupiter.api.Assertions.assertEquals(StatusVenda.CONCLUIDA, receipt.getStatus());
    }
}
