package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.CancelarVendaDTO;
import com.intera.adegaunderground.dto.DevolucaoParcialRequestDTO;
import com.intera.adegaunderground.dto.ItemDevolucaoRequestDTO;
import com.intera.adegaunderground.dto.FecharCaixaDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.repository.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * Concorrência no caixa e no cancelamento. A trava de linha do banco (SELECT ... FOR UPDATE) é simulada por um
 * ReentrantLock adquirido na leitura com trava e liberado só no "commit" (fim da transação). A primeira
 * transação só segue depois que a segunda já está na fila da trava, então a ordem é determinística.
 *
 * Isto valida a lógica do serviço (travar antes de ler, revalidar o estado depois da trava). O comportamento
 * real do MySQL (FOR UPDATE / LOCK IN SHARE MODE) precisa de banco e não é coberto aqui.
 */
class CashRegisterConcurrencyTest {

    /** Uma linha travável; liberar = commit. */
    static final class RowLock {
        final ReentrantLock lock = new ReentrantLock(true);

        <T> T acquire(T row) {
            lock.lock();
            return row;
        }

        void commit() {
            while (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }

        void awaitSomeoneQueued() {
            long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!lock.hasQueuedThreads()) {
                if (System.nanoTime() > limit) throw new IllegalStateException("a segunda transação não chegou na trava");
                Thread.onSpinWait();
            }
        }
    }

    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private RowLock row;
    private Funcionario junior;

    @BeforeEach
    void setUp() {
        row = new RowLock();
        junior = new Funcionario();
        junior.setIdFuncionario(3);
        junior.setNomeUsuario("Junior");
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    /** Roda o corpo como uma transação de outra thread, com usuário logado, e libera a trava no fim. */
    private Future<Object> transaction(Callable<Object> body) {
        return pool.submit(() -> {
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("junior@adega.com", null, List.of()));
            try {
                return body.call();
            } catch (Exception e) {
                return e;
            } finally {
                row.commit();
                SecurityContextHolder.clearContext();
            }
        });
    }

    private static void assertConflict(Object result) {
        assertInstanceOf(ResponseStatusException.class, result, "esperava 409, veio " + result);
        assertEquals(HttpStatus.CONFLICT, ((ResponseStatusException) result).getStatusCode());
    }

    // ---------------------------------------------------------------- caixa

    private CaixaRepository registers;
    private MovimentoCaixaRepository movements;
    private CaixaService cashService;
    private Caixa register;
    private final List<MovimentoCaixa> savedMovements = new CopyOnWriteArrayList<>();

    /** Caixa com R$ 300 em dinheiro; o esperado desconta as sangrias e devoluções já gravadas (como a view). */
    private void cashRegisterWith300(AtomicBoolean holdFirstReader) {
        registers = mock(CaixaRepository.class);
        movements = mock(MovimentoCaixaRepository.class);
        FuncionarioRepository employees = mock(FuncionarioRepository.class);
        when(employees.findByEmail("junior@adega.com")).thenReturn(Optional.of(junior));
        cashService = new CaixaService(registers, employees, mock(EventoPagamentoRepository.class), movements,
                mock(CursorQueryRepository.class));

        register = new Caixa();
        register.setIdCaixa(5);
        register.setResponsavel(junior);
        register.setFundoInicial(new BigDecimal("100.00"));
        register.setStatus(StatusCaixa.ABERTO);

        when(registers.findParaFechar(5)).thenAnswer(i -> Optional.of(row.acquire(register)));
        when(registers.findParaMovimentar(5)).thenAnswer(i -> Optional.of(row.acquire(register)));
        when(registers.save(any(Caixa.class))).thenAnswer(i -> i.getArgument(0));
        when(movements.save(any(MovimentoCaixa.class))).thenAnswer(i -> {
            savedMovements.add(i.getArgument(0));
            return i.getArgument(0);
        });
        when(registers.calcularValorEsperado(5)).thenAnswer(i -> {
            if (holdFirstReader.compareAndSet(true, false)) {
                row.awaitSomeoneQueued();
            }
            BigDecimal withdrawn = savedMovements.stream()
                    .filter(m -> m.getTipo() != TipoMovimentoCaixa.ENTRADA_ADICIONAL)
                    .map(MovimentoCaixa::getValor).reduce(BigDecimal.ZERO, BigDecimal::add);
            return new BigDecimal("300.00").subtract(withdrawn);
        });
    }

    @Test
    void withdrawalDuringClosingWaitsAndThenFindsTheRegisterClosed() throws Exception {
        cashRegisterWith300(new AtomicBoolean(true));

        Future<Object> closing = transaction(() -> cashService.fechar(5, new FecharCaixaDTO(new BigDecimal("300"), null)));
        while (!row.lock.isLocked()) Thread.onSpinWait();
        Future<Object> withdrawal = transaction(() -> cashService.registrarSangria(5, new BigDecimal("50"), "banco"));

        Caixa closed = (Caixa) closing.get(10, TimeUnit.SECONDS);
        assertConflict(withdrawal.get(10, TimeUnit.SECONDS));
        assertEquals(new BigDecimal("300.00"), closed.getValorEsperado());
        assertEquals(BigDecimal.ZERO.setScale(2), closed.getDiferenca());
        assertTrue(savedMovements.isEmpty());
    }

    @Test
    void closingDuringWithdrawalWaitsAndCountsTheWithdrawal() throws Exception {
        cashRegisterWith300(new AtomicBoolean(true));

        Future<Object> withdrawal = transaction(() -> cashService.registrarSangria(5, new BigDecimal("200"), "banco"));
        while (!row.lock.isLocked()) Thread.onSpinWait();
        Future<Object> closing = transaction(() -> cashService.fechar(5, new FecharCaixaDTO(new BigDecimal("100"), null)));

        assertInstanceOf(MovimentoCaixa.class, withdrawal.get(10, TimeUnit.SECONDS));
        Caixa closed = (Caixa) closing.get(10, TimeUnit.SECONDS);
        assertEquals(new BigDecimal("100.00"), closed.getValorEsperado());
        assertEquals(BigDecimal.ZERO.setScale(2), closed.getDiferenca());
    }

    @Test
    void twoSimultaneousWithdrawalsCannotTakeMoreThanTheCashInTheDrawer() throws Exception {
        cashRegisterWith300(new AtomicBoolean(true));

        Future<Object> first = transaction(() -> cashService.registrarSangria(5, new BigDecimal("200"), "a"));
        while (!row.lock.isLocked()) Thread.onSpinWait();
        Future<Object> second = transaction(() -> cashService.registrarSangria(5, new BigDecimal("200"), "b"));

        assertInstanceOf(MovimentoCaixa.class, first.get(10, TimeUnit.SECONDS));
        assertConflict(second.get(10, TimeUnit.SECONDS));
        assertEquals(1, savedMovements.size());
    }

    /** Cancelamento de uma venda de R$ 200 em dinheiro, devolvida pelo caixa 5 (trava simulada só no caixa). */
    private CancelamentoVendaService cashSaleOf200() {
        EventoRepository events = mock(EventoRepository.class);
        EventoPagamentoRepository payments = mock(EventoPagamentoRepository.class);
        MovimentoEstoqueRepository stockLedger = mock(MovimentoEstoqueRepository.class);
        ProdutoRepository products = mock(ProdutoRepository.class);
        FuncionarioRepository employees = mock(FuncionarioRepository.class);
        when(employees.findByEmail("junior@adega.com")).thenReturn(Optional.of(junior));

        Evento sale = new Evento();
        sale.setIdEvento(10);
        sale.setTipo(TipoEvento.VENDA);
        sale.setStatus(StatusVenda.CONCLUIDA);
        when(events.findParaCancelar(10)).thenReturn(Optional.of(sale));
        when(events.save(any(Evento.class))).thenAnswer(i -> i.getArgument(0));
        when(payments.findDivisaoDaVenda(10))
                .thenReturn(List.of(SaleCancellationTest.payment("DINHEIRO", true, false, "200.00")));
        MovimentoEstoque soldOne = new MovimentoEstoque();
        ReflectionTestUtils.setField(soldOne, "id", 1);
        soldOne.setIdProduto(7);
        soldOne.setTipo(TipoMovimentoEstoque.VENDA);
        soldOne.setQuantidadeDelta(-1);
        when(stockLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(soldOne));
        Produto beer = new Produto();
        beer.setIdProduto(7);
        beer.setQtdUnidade(4);
        when(products.findById(7)).thenReturn(Optional.of(beer));
        MovimentoVolumeRepository volumeLedger = mock(MovimentoVolumeRepository.class);
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of());
        return new CancelamentoVendaService(events, payments, stockLedger, volumeLedger, products,
                mock(UnidadeBebidaRepository.class), employees, mock(MovimentacaoEstoqueService.class),
                cashService, mock(DevolucaoRepository.class),
                mock(SaldoDevedorService.class), mock(EntityManager.class));
    }

    @Test
    void refundDuringWithdrawalWaitsAndCannotTakeMoreThanWhatIsLeft() throws Exception {
        cashRegisterWith300(new AtomicBoolean(true));
        CancelamentoVendaService cancellation = cashSaleOf200();

        Future<Object> withdrawal = transaction(() -> cashService.registrarSangria(5, new BigDecimal("200"), "banco"));
        while (!row.lock.isLocked()) Thread.onSpinWait();
        Future<Object> refund = transaction(() -> cancellation.cancelarTotal(10, new CancelarVendaDTO("x", 5)));

        assertInstanceOf(MovimentoCaixa.class, withdrawal.get(10, TimeUnit.SECONDS));
        assertConflict(refund.get(10, TimeUnit.SECONDS));
        assertEquals(List.of(TipoMovimentoCaixa.SANGRIA), savedMovements.stream().map(MovimentoCaixa::getTipo).toList());
    }

    @Test
    void withdrawalDuringRefundWaitsAndCannotTakeMoreThanWhatIsLeft() throws Exception {
        cashRegisterWith300(new AtomicBoolean(true));
        CancelamentoVendaService cancellation = cashSaleOf200();

        Future<Object> refund = transaction(() -> cancellation.cancelarTotal(10, new CancelarVendaDTO("x", 5)));
        while (!row.lock.isLocked()) Thread.onSpinWait();
        Future<Object> withdrawal = transaction(() -> cashService.registrarSangria(5, new BigDecimal("200"), "banco"));

        assertInstanceOf(Evento.class, refund.get(10, TimeUnit.SECONDS));
        assertConflict(withdrawal.get(10, TimeUnit.SECONDS));
        assertEquals(List.of(TipoMovimentoCaixa.DEVOLUCAO_DINHEIRO),
                savedMovements.stream().map(MovimentoCaixa::getTipo).toList());
    }

    // ---------------------------------------------------------------- cancelamento

    @Test
    void twoRefundsOfTheSameSaleReturnStockAndCashOnlyOnce() throws Exception {
        EventoRepository events = mock(EventoRepository.class);
        EventoPagamentoRepository payments = mock(EventoPagamentoRepository.class);
        MovimentoEstoqueRepository stockLedger = mock(MovimentoEstoqueRepository.class);
        MovimentoVolumeRepository volumeLedger = mock(MovimentoVolumeRepository.class);
        ProdutoRepository products = mock(ProdutoRepository.class);
        FuncionarioRepository employees = mock(FuncionarioRepository.class);
        MovimentacaoEstoqueService ledgerWriter = mock(MovimentacaoEstoqueService.class);
        CaixaService registersService = mock(CaixaService.class);
        when(employees.findByEmail("junior@adega.com")).thenReturn(Optional.of(junior));
        CancelamentoVendaService cancellation = new CancelamentoVendaService(events, payments, stockLedger,
                volumeLedger, products, mock(UnidadeBebidaRepository.class), employees, ledgerWriter,
                registersService, mock(DevolucaoRepository.class),
                mock(SaldoDevedorService.class), mock(EntityManager.class));

        Evento sale = new Evento();
        sale.setIdEvento(10);
        sale.setTipo(TipoEvento.VENDA);
        sale.setStatus(StatusVenda.CONCLUIDA);
        when(events.findParaCancelar(10)).thenAnswer(i -> Optional.of(row.acquire(sale)));
        when(events.save(any(Evento.class))).thenAnswer(i -> i.getArgument(0));

        AtomicBoolean holdFirst = new AtomicBoolean(true);
        when(payments.findDivisaoDaVenda(10)).thenAnswer(i -> {
            if (holdFirst.compareAndSet(true, false)) row.awaitSomeoneQueued();
            return List.of(SaleCancellationTest.payment("DINHEIRO", true, false, "25.00"));
        });
        MovimentoEstoque soldOne = new MovimentoEstoque();
        ReflectionTestUtils.setField(soldOne, "id", 1);
        soldOne.setIdProduto(7);
        soldOne.setTipo(TipoMovimentoEstoque.VENDA);
        soldOne.setQuantidadeDelta(-1);
        when(stockLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(soldOne));
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of());
        Produto beer = new Produto();
        beer.setIdProduto(7);
        beer.setQtdUnidade(4);
        when(products.findById(7)).thenReturn(Optional.of(beer));
        Caixa drawer = new Caixa();
        drawer.setIdCaixa(5);
        when(registersService.travarParaDevolucao(5)).thenReturn(drawer);

        Future<Object> first = transaction(() -> cancellation.cancelarTotal(10, new CancelarVendaDTO("a", 5)));
        while (!row.lock.isLocked()) Thread.onSpinWait();
        Future<Object> second = transaction(() -> cancellation.cancelarTotal(10, new CancelarVendaDTO("b", 5)));

        assertInstanceOf(Evento.class, first.get(10, TimeUnit.SECONDS));
        assertConflict(second.get(10, TimeUnit.SECONDS));
        assertEquals(5, beer.getQtdUnidade());
        verify(registersService, times(1)).registrarDevolucaoDinheiro(any(), any(), any(), any(), any());
        verify(ledgerWriter, times(1)).registrarEstoque(any(), any(), anyInt(), anyInt(), any(), any());
        assertEquals("a", sale.getMotivoCancelamento());
    }

    @Test
    void twoSimultaneousPartialReturnsCannotReturnMoreThanWasSold() throws Exception {
        EventoRepository events = mock(EventoRepository.class);
        ItemEventoRepository saleItems = mock(ItemEventoRepository.class);
        DevolucaoRepository returns = mock(DevolucaoRepository.class);
        FormaPagamentoRepository forms = mock(FormaPagamentoRepository.class);
        ProdutoRepository products = mock(ProdutoRepository.class);
        FuncionarioRepository employees = mock(FuncionarioRepository.class);
        MovimentacaoEstoqueService ledgerWriter = mock(MovimentacaoEstoqueService.class);
        CaixaService registersService = mock(CaixaService.class);
        when(employees.findByEmail("junior@adega.com")).thenReturn(Optional.of(junior));
        DevolucaoParcialService partial = new DevolucaoParcialService(events, saleItems, returns, forms,
                mock(MovimentoVolumeRepository.class), products, mock(UnidadeBebidaRepository.class),
                mock(SaldoDevedorService.class), employees, ledgerWriter, registersService, mock(EntityManager.class),
                mock(com.intera.adegaunderground.repository.EventoComboItemRepository.class));

        Evento sale = new Evento();
        sale.setIdEvento(10);
        sale.setTipo(TipoEvento.VENDA);
        sale.setStatus(StatusVenda.CONCLUIDA);
        sale.setTotal(new BigDecimal("100.00"));
        when(events.findParaCancelar(10)).thenAnswer(i -> Optional.of(row.acquire(sale)));
        Caixa drawer = new Caixa();
        drawer.setIdCaixa(5);
        drawer.setStatus(StatusCaixa.ABERTO);
        when(registersService.travarParaDevolucao(5)).thenReturn(drawer);
        FormaPagamento pix = new FormaPagamento();
        pix.setCodigo("PIX");
        pix.setEhDinheiro(false);
        pix.setGeraSaldoDevedor(false);
        when(forms.findByCodigoAndAtivoTrue("PIX")).thenReturn(Optional.of(pix));

        Categoria unit = new Categoria();
        unit.setCategoria(CategoriaBebida.BEBIDA_UNIDADE);
        Produto beer = new Produto();
        beer.setIdProduto(7);
        beer.setCategoria(unit);
        beer.setQtdUnidade(4);
        when(products.findById(7)).thenReturn(Optional.of(beer));
        ItemEvento soldTwo = new ItemEvento();
        soldTwo.setProduto(beer);
        soldTwo.setQuantidade(2);
        when(saleItems.findItensDaVenda(10)).thenReturn(List.of(soldTwo));

        // O "banco" de devoluções: o que a primeira gravou aparece para a segunda depois do commit.
        List<Devolucao> committed = new CopyOnWriteArrayList<>();
        when(returns.save(any(Devolucao.class))).thenAnswer(i -> {
            committed.add(i.getArgument(0));
            return i.getArgument(0);
        });
        AtomicBoolean holdFirst = new AtomicBoolean(true);
        when(returns.quantidadesDevolvidas(10)).thenAnswer(i -> {
            if (holdFirst.compareAndSet(true, false)) row.awaitSomeoneQueued();
            int already = committed.stream().flatMap(d -> d.getItens().stream())
                    .mapToInt(DevolucaoItem::getQuantidade).sum();
            List<Object[]> rows = new java.util.ArrayList<>();
            if (already > 0) rows.add(new Object[]{7, (long) already});
            return rows;
        });
        when(returns.valorDevolvido(10)).thenAnswer(i -> committed.stream()
                .map(Devolucao::getValorTotal).reduce(BigDecimal.ZERO, BigDecimal::add));

        DevolucaoParcialRequestDTO both = new DevolucaoParcialRequestDTO("x", 5, "PIX", new BigDecimal("20.00"),
                List.of(new ItemDevolucaoRequestDTO(7, 2, new BigDecimal("20.00"), true)));
        Future<Object> first = transaction(() -> partial.registrar(10, both));
        while (!row.lock.isLocked()) Thread.onSpinWait();
        Future<Object> second = transaction(() -> partial.registrar(10, both));

        assertInstanceOf(Devolucao.class, first.get(10, TimeUnit.SECONDS));
        assertConflict(second.get(10, TimeUnit.SECONDS));
        assertEquals(1, committed.size());
        assertEquals(6, beer.getQtdUnidade());
        verify(ledgerWriter, times(1)).registrarEstoque(any(), any(), anyInt(), anyInt(), any(), any());
    }
}
