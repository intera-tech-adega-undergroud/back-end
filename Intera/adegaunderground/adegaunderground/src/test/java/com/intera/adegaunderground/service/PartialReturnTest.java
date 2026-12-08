package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.DevolucaoParcialRequestDTO;
import com.intera.adegaunderground.dto.ItemDevolucaoRequestDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Devolução parcial (DevolucaoParcialService) com o banco simulado. Só testes unitários: as migrations 011 e
 * 012 ainda não estão aplicadas no banco local.
 */
class PartialReturnTest {
    EventoRepository events;
    ItemEventoRepository saleItems;
    DevolucaoRepository returns;
    FormaPagamentoRepository forms;
    MovimentoVolumeRepository volumeLedger;
    ProdutoRepository products;
    UnidadeBebidaRepository bottles;
    ClienteRepository clients;
    FuncionarioRepository employees;
    MovimentacaoEstoqueService ledgerWriter;
    CaixaService registers;
    EntityManager em;
    DevolucaoParcialService service;

    Funcionario junior;
    Evento sale;
    Caixa register;
    final List<Devolucao> saved = new ArrayList<>();

    private com.intera.adegaunderground.repository.EventoComboItemRepository comboSnapshots =
            mock(com.intera.adegaunderground.repository.EventoComboItemRepository.class);

    @BeforeEach
    void setUp() {
        events = mock(EventoRepository.class);
        saleItems = mock(ItemEventoRepository.class);
        returns = mock(DevolucaoRepository.class);
        forms = mock(FormaPagamentoRepository.class);
        volumeLedger = mock(MovimentoVolumeRepository.class);
        products = mock(ProdutoRepository.class);
        bottles = mock(UnidadeBebidaRepository.class);
        clients = mock(ClienteRepository.class);
        when(clients.save(any(Cliente.class))).thenAnswer(i -> i.getArgument(0));
        employees = mock(FuncionarioRepository.class);
        ledgerWriter = mock(MovimentacaoEstoqueService.class);
        registers = mock(CaixaService.class);
        em = mock(EntityManager.class);
        service = new DevolucaoParcialService(events, saleItems, returns, forms, volumeLedger, products, bottles,
                new SaldoDevedorService(em, clients), employees, ledgerWriter, registers, em, comboSnapshots);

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
        sale.setTotal(new BigDecimal("100.00"));
        when(events.findParaCancelar(10)).thenReturn(Optional.of(sale));

        // Caixa da devolução (5) diferente do caixa da venda: permitido.
        register = new Caixa();
        register.setIdCaixa(5);
        register.setStatus(StatusCaixa.ABERTO);
        when(registers.travarParaDevolucao(5)).thenReturn(register);

        form("DINHEIRO", true, false);
        form("PIX", false, false);
        form("FIADO", false, true);
        when(returns.quantidadesDevolvidas(10)).thenReturn(List.of());
        when(returns.valorDevolvido(10)).thenReturn(BigDecimal.ZERO);
        when(returns.save(any(Devolucao.class))).thenAnswer(i -> {
            Devolucao d = i.getArgument(0);
            d.setIdDevolucao(77);
            saved.add(d);
            return d;
        });
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of());
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void form(String code, boolean cash, boolean credit) {
        FormaPagamento f = new FormaPagamento();
        f.setCodigo(code);
        f.setDescricao(code);
        f.setEhDinheiro(cash);
        f.setGeraSaldoDevedor(credit);
        when(forms.findByCodigoAndAtivoTrue(code)).thenReturn(Optional.of(f));
    }

    private Produto product(int id, CategoriaBebida category, int stock) {
        Categoria c = new Categoria();
        c.setCategoria(category);
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setCategoria(c);
        p.setQtdUnidade(stock);
        when(products.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    private void sold(Object... productAndQuantity) {
        List<ItemEvento> items = new ArrayList<>();
        for (int i = 0; i < productAndQuantity.length; i += 2) {
            ItemEvento item = new ItemEvento();
            item.setProduto((Produto) productAndQuantity[i]);
            item.setQuantidade((Integer) productAndQuantity[i + 1]);
            items.add(item);
        }
        when(saleItems.findItensDaVenda(10)).thenReturn(items);
    }

    private static ItemDevolucaoRequestDTO item(int product, int quantity, String value, boolean backToStock) {
        return new ItemDevolucaoRequestDTO(product, quantity, new BigDecimal(value), backToStock);
    }

    private static DevolucaoParcialRequestDTO request(String form, String total, ItemDevolucaoRequestDTO... items) {
        return new DevolucaoParcialRequestDTO(" garrafa trincada ", 5, form, new BigDecimal(total), List.of(items));
    }

    private static void assertStatus(HttpStatus expected, org.junit.jupiter.api.function.Executable action) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, action);
        assertEquals(expected, e.getStatusCode());
    }

    private void nothingWasWritten() {
        assertTrue(saved.isEmpty());
        verify(registers, never()).registrarDevolucaoDinheiro(any(), any(), any(), any(), any(), any());
        verifyNoInteractions(ledgerWriter);
    }

    @Test
    void cashRefundReturnsTheChosenUnitsToStockAndRecordsTheMovementWithTheReturn() {
        Produto beer = product(7, CategoriaBebida.BEBIDA_UNIDADE, 4);
        Produto chips = product(8, CategoriaBebida.DIVERSOS, 10);
        sold(beer, 3, chips, 2);

        Devolucao d = service.registrar(10, request("DINHEIRO", "25.00",
                item(7, 2, "20.00", true), item(8, 1, "5.00", false)));

        assertEquals(10, d.getIdEvento());
        assertSame(register, d.getCaixa());
        assertSame(junior, d.getFuncionario());
        assertEquals("garrafa trincada", d.getMotivo());
        assertEquals(2, d.getItens().size());
        assertSame(d, d.getItens().get(0).getDevolucao());
        verify(registers).registrarDevolucaoDinheiro(register, 10, 77, new BigDecimal("25.00"), "garrafa trincada", junior);
        // Só o item com retornaEstoque volta, como DEVOLUCAO e com a venda.
        assertEquals(6, beer.getQtdUnidade());
        assertEquals(10, chips.getQtdUnidade());
        verify(em).refresh(beer, LockModeType.PESSIMISTIC_WRITE);
        verify(ledgerWriter).registrarEstoque(beer, TipoMovimentoEstoque.DEVOLUCAO, 2, 4, 10, 3);
        verify(ledgerWriter, times(1)).registrarEstoque(any(), any(), anyInt(), anyInt(), any(), any());
        // A venda continua concluída.
        assertEquals(StatusVenda.CONCLUIDA, sale.getStatus());
    }

    @Test
    void locksTheSaleThenTheRegisterBeforeAnyPlainRead() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);

        service.registrar(10, request("PIX", "10.00", item(7, 1, "10.00", false)));

        InOrder order = inOrder(events, registers, employees, saleItems);
        order.verify(events).findParaCancelar(10);
        order.verify(registers).travarParaDevolucao(5);
        order.verify(employees).findByEmail("junior@adega.com");
        order.verify(saleItems).findItensDaVenda(10);
    }

    @Test
    void electronicRefundDoesNotTouchTheDrawer() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);

        service.registrar(10, request("pix", "10.00", item(7, 1, "10.00", false)));

        assertEquals("PIX", saved.get(0).getFormaReembolso().getCodigo());
        verify(registers, never()).registrarDevolucaoDinheiro(any(), any(), any(), any(), any(), any());
        verifyNoInteractions(ledgerWriter);
    }

    @Test
    void itemsMustAddUpToTheTotal() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);

        assertThrows(IllegalArgumentException.class, () -> service.registrar(10,
                request("DINHEIRO", "25.00", item(7, 1, "10.00", true), item(7, 1, "10.00", false))));
        nothingWasWritten();
    }

    @Test
    void cannotReturnMoreThanWasSoldCountingEarlierReturnsAndRepeatedLines() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);
        List<Object[]> earlier = new ArrayList<>();
        earlier.add(new Object[]{7, 2L});
        when(returns.quantidadesDevolvidas(10)).thenReturn(earlier);

        // 2 já devolvidas + 1 + 1 = 4 > 3 vendidas (o mesmo produto em duas linhas soma).
        assertStatus(HttpStatus.CONFLICT, () -> service.registrar(10,
                request("PIX", "20.00", item(7, 1, "10.00", true), item(7, 1, "10.00", false))));
        nothingWasWritten();

        service.registrar(10, request("PIX", "10.00", item(7, 1, "10.00", true)));
        assertEquals(1, saved.size());
    }

    @Test
    void onlyProductsOfTheSaleCanBeReturned() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);

        assertThrows(IllegalArgumentException.class,
                () -> service.registrar(10, request("PIX", "10.00", item(99, 1, "10.00", false))));
        nothingWasWritten();
    }

    @Test
    void totalReturnedCannotExceedTheRecordedSaleTotal() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);
        when(returns.valorDevolvido(10)).thenReturn(new BigDecimal("95.00"));

        assertStatus(HttpStatus.CONFLICT,
                () -> service.registrar(10, request("PIX", "10.00", item(7, 1, "10.00", false))));
        nothingWasWritten();
    }

    @Test
    void cancelledSaleClosedRegisterUnknownSaleAndUnknownFormAreRejected() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);
        DevolucaoParcialRequestDTO ok = request("PIX", "10.00", item(7, 1, "10.00", false));

        sale.setStatus(StatusVenda.CANCELADA);
        assertStatus(HttpStatus.CONFLICT, () -> service.registrar(10, ok));
        sale.setStatus(StatusVenda.CONCLUIDA);

        register.setStatus(StatusCaixa.FECHADO);
        assertStatus(HttpStatus.CONFLICT, () -> service.registrar(10, ok));
        register.setStatus(StatusCaixa.ABERTO);

        when(events.findParaCancelar(11)).thenReturn(Optional.empty());
        assertStatus(HttpStatus.NOT_FOUND, () -> service.registrar(11, ok));

        // D-T: devolução não toca recebimento de fiado.
        Evento receipt = new Evento();
        receipt.setIdEvento(12);
        receipt.setTipo(com.intera.adegaunderground.entity.TipoEvento.RECEBIMENTO);
        when(events.findParaCancelar(12)).thenReturn(Optional.of(receipt));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.registrar(12, ok));

        assertThrows(IllegalArgumentException.class,
                () -> service.registrar(10, request("CHEQUE", "10.00", item(7, 1, "10.00", false))));
        nothingWasWritten();
    }

    @Test
    void creditRefundLowersTheCustomersDebtButNeverBelowZero() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);
        Cliente carlos = new Cliente();
        carlos.setIdCliente(2);
        carlos.setSaldoDevedor(new BigDecimal("30.00"));
        sale.setCliente(carlos);
        when(em.find(Cliente.class, 2, LockModeType.PESSIMISTIC_WRITE)).thenReturn(carlos);

        // Saldo suficiente: abate exatamente o valor da devolução.
        service.registrar(10, request("FIADO", "10.00", item(7, 1, "10.00", false)));
        assertEquals(new BigDecimal("20.00"), carlos.getSaldoDevedor());
        verify(registers, never()).registrarDevolucaoDinheiro(any(), any(), any(), any(), any(), any());

        // Saldo insuficiente (parte do fiado já foi paga): 409 e o saldo não muda.
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrar(10, request("FIADO", "25.00", item(7, 1, "25.00", false))));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains("já foi paga"), e.getReason());
        assertEquals(new BigDecimal("20.00"), carlos.getSaldoDevedor());

        // Saldo igual ao valor: permitido, zera.
        service.registrar(10, request("FIADO", "20.00", item(7, 1, "20.00", false)));
        assertEquals(new BigDecimal("0.00"), carlos.getSaldoDevedor());
    }

    @Test
    void creditRefundNeedsACustomerOnTheSale() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);

        assertStatus(HttpStatus.CONFLICT,
                () -> service.registrar(10, request("FIADO", "10.00", item(7, 1, "10.00", false))));
        nothingWasWritten();
    }

    @Test
    void oldComboSaleWithoutRecordedCompositionCannotGoBackToStock() {
        sold(product(20, CategoriaBebida.COMBO, 0), 1);
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of());   // venda anterior à 019

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrar(10, request("PIX", "30.00", item(20, 1, "30.00", true))));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains("anterior ao registro da composição"), e.getReason());
        assertTrue(e.getReason().contains("retornaEstoque=false"), e.getReason());
        nothingWasWritten();

        service.registrar(10, request("PIX", "30.00", item(20, 1, "30.00", false)));
        verifyNoInteractions(ledgerWriter);
    }

    // Item 15: componentes voltam pela composição GRAVADA na venda (o cadastro atual do combo não é lido).
    @Test
    void comboComponentsGoBackInProportionToTheReturnedCombos() {
        Produto combo = product(20, CategoriaBebida.COMBO, 0);
        Produto beer = product(7, CategoriaBebida.BEBIDA_UNIDADE, 10);
        Produto ice = product(8, CategoriaBebida.DIVERSOS, 5);
        sold(combo, 3, beer, 1);   // 3 combos (4 cervejas + 1 gelo cada) e 1 cerveja avulsa
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of(
                new com.intera.adegaunderground.entity.EventoComboItem(10, 20, 7, 4, 12),
                new com.intera.adegaunderground.entity.EventoComboItem(10, 20, 8, 1, 3)));

        // 2 combos de volta ao estoque + a cerveja avulsa de volta.
        service.registrar(10, request("PIX", "70.00", item(20, 2, "60.00", true), item(7, 1, "10.00", true)));

        // cerveja: 2 × 4 (combos) + 1 (avulsa) = 9, um movimento por produto; gelo: 2 × 1.
        assertEquals(19, beer.getQtdUnidade());
        assertEquals(7, ice.getQtdUnidade());
        verify(ledgerWriter).registrarEstoque(beer, TipoMovimentoEstoque.DEVOLUCAO, 9, 10, 10, 3);
        verify(ledgerWriter).registrarEstoque(ice, TipoMovimentoEstoque.DEVOLUCAO, 2, 5, 10, 3);
        verify(ledgerWriter, times(2)).registrarEstoque(any(), any(), anyInt(), anyInt(), any(), any());
        verify(ledgerWriter, never()).registrarEstoque(eq(combo), any(), anyInt(), anyInt(), any(), any());
        // Travas dos produtos em ordem de id.
        InOrder locks = inOrder(em);
        locks.verify(em).refresh(beer, LockModeType.PESSIMISTIC_WRITE);
        locks.verify(em).refresh(ice, LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    void comboReturnsAreLimitedByTheCombosSoldSoComponentsNeverGoBackTwice() {
        product(7, CategoriaBebida.BEBIDA_UNIDADE, 10);
        sold(product(20, CategoriaBebida.COMBO, 0), 2);
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of(
                new com.intera.adegaunderground.entity.EventoComboItem(10, 20, 7, 4, 8)));
        List<Object[]> earlier = new ArrayList<>();
        earlier.add(new Object[]{20, 2L});   // os 2 combos já voltaram numa devolução anterior
        when(returns.quantidadesDevolvidas(10)).thenReturn(earlier);

        assertStatus(HttpStatus.CONFLICT,
                () -> service.registrar(10, request("PIX", "30.00", item(20, 1, "30.00", true))));
        nothingWasWritten();
    }

    @Test
    void comboWithADoseComponentGivesTheMlBackUsingAllDosesOfTheSale() {
        // 2 combos com 1 dose (50 ml) cada + 1 dose avulsa = 3 doses, 150 ml da garrafa 1.
        Produto combo = product(20, CategoriaBebida.COMBO, 0);
        product(30, CategoriaBebida.BEBIDA_FRACIONADA, 0);
        sold(combo, 2, product(30, CategoriaBebida.BEBIDA_FRACIONADA, 0), 1);
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of(
                new com.intera.adegaunderground.entity.EventoComboItem(10, 20, 30, 1, 2)));
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                volume(1, 1, TipoMovimentoVolume.VENDA, -150, 30)));
        UnidadeBebida bottle = new UnidadeBebida();
        bottle.setIdUnidadeBebida(1);
        bottle.setMlAtual(100);
        bottle.setStatus(StatusBebida.ABERTO);
        when(em.find(UnidadeBebida.class, 1, LockModeType.PESSIMISTIC_WRITE)).thenReturn(bottle);

        service.registrar(10, request("PIX", "30.00", item(20, 1, "30.00", true)));

        assertEquals(150, bottle.getMlAtual());
        verify(ledgerWriter).registrarVolume(bottle, TipoMovimentoVolume.CANCELAMENTO, 50, 100, 30, 10, 3);
    }

    private static MovimentoVolume volume(int id, int bottle, TipoMovimentoVolume type, int ml, int soldProduct) {
        MovimentoVolume m = new MovimentoVolume();
        ReflectionTestUtils.setField(m, "id", id);
        m.setIdUnidadeBebida(bottle);
        m.setTipo(type);
        m.setMlDelta(ml);
        m.setIdProdutoVendido(soldProduct);
        m.setIdEvento(10);
        return m;
    }

    @Test
    void doseReturnsTheMlItActuallyUsedToTheBottlesItCameFrom() {
        // 3 doses de 50 ml: 30 ml da garrafa 1 (esgotou) e 120 ml da garrafa 2.
        sold(product(30, CategoriaBebida.BEBIDA_FRACIONADA, 0), 3);
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                volume(1, 1, TipoMovimentoVolume.VENDA, -30, 30),
                volume(2, 2, TipoMovimentoVolume.ABERTURA, 0, 30),
                volume(3, 2, TipoMovimentoVolume.VENDA, -120, 30)));
        UnidadeBebida first = new UnidadeBebida();
        first.setIdUnidadeBebida(1);
        first.setMlAtual(0);
        first.setStatus(StatusBebida.ESGOTADA);
        UnidadeBebida second = new UnidadeBebida();
        second.setIdUnidadeBebida(2);
        second.setMlAtual(880);
        second.setStatus(StatusBebida.ABERTO);
        when(em.find(UnidadeBebida.class, 1, LockModeType.PESSIMISTIC_WRITE)).thenReturn(first);
        when(em.find(UnidadeBebida.class, 2, LockModeType.PESSIMISTIC_WRITE)).thenReturn(second);

        service.registrar(10, request("PIX", "20.00", item(30, 2, "20.00", true)));

        // 2 doses = 100 ml: primeiro a garrafa usada por último (120 disponíveis), nada para a 1.
        assertEquals(980, second.getMlAtual());
        assertEquals(0, first.getMlAtual());
        verify(ledgerWriter).registrarVolume(second, TipoMovimentoVolume.CANCELAMENTO, 100, 880, 30, 10, 3);
        verify(em, never()).find(UnidadeBebida.class, 1, LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    void mlAllocationSkipsWhatEarlierReturnsAlreadyGaveBack() {
        List<MovimentoVolume> ledger = List.of(
                volume(1, 1, TipoMovimentoVolume.VENDA, -30, 30),
                volume(3, 2, TipoMovimentoVolume.VENDA, -120, 30),
                volume(4, 2, TipoMovimentoVolume.CANCELAMENTO, 100, 30),
                volume(5, 9, TipoMovimentoVolume.VENDA, -60, 31));

        // Sobra 20 ml na garrafa 2 e 30 ml na 1: a terceira dose (50 ml) volta 20 + 30.
        assertEquals(Map.of(1, 30, 2, 20), DevolucaoParcialService.alocarMl(ledger, 30, 3, 1));
        // O ml por dose vem do livro da venda (150 ml / 3 doses); devolver mais que o que sobrou é erro.
        assertThrows(IllegalStateException.class, () -> DevolucaoParcialService.alocarMl(ledger, 30, 3, 2));
        // Sem consumo registrado (ou não divisível), não há como calcular: pede retornaEstoque=false.
        assertThrows(ResponseStatusException.class, () -> DevolucaoParcialService.alocarMl(ledger, 32, 1, 1));
        assertThrows(ResponseStatusException.class, () -> DevolucaoParcialService.alocarMl(ledger, 31, 7, 1));
    }

    @Test
    void cashRefundLargerThanTheDrawerIsRejectedByTheRegister() {
        sold(product(7, CategoriaBebida.BEBIDA_UNIDADE, 4), 3);
        when(registers.registrarDevolucaoDinheiro(any(), any(), any(), any(), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "maior que o dinheiro em caixa"));

        assertStatus(HttpStatus.CONFLICT,
                () -> service.registrar(10, request("DINHEIRO", "10.00", item(7, 1, "10.00", true))));
        // A transação inteira é desfeita; o estoque não chegou a ser mexido.
        verifyNoInteractions(ledgerWriter);
    }

    // ---- Etapa 3: DRINK devolvido pela composição gravada na venda ----

    private UnidadeBebida lockedBottle(int id, int ml, StatusBebida status) {
        UnidadeBebida u = new UnidadeBebida();
        u.setIdUnidadeBebida(id);
        u.setMlAtual(ml);
        u.setStatus(status);
        when(em.find(UnidadeBebida.class, id, LockModeType.PESSIMISTIC_WRITE)).thenReturn(u);
        return u;
    }

    private static EventoComboItem drinkLine(int drink, int component, int perDrink, int total, Integer ml) {
        return new EventoComboItem(10, drink, component, perDrink, total, ml);
    }

    @Test
    void drinkReturnGivesBackExactlyTheMlPerIngredientAndTheUnitsOfTheReturnedDrinks() {
        // 3 Copões (11): 40 ml de vodka (garrafa 50, produto 4) + 1 gelo (9) cada.
        Produto copao = product(11, CategoriaBebida.DRINK, 0);
        Produto ice = product(9, CategoriaBebida.DIVERSOS, 5);
        sold(copao, 3);
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of(
                drinkLine(11, 4, 1, 3, 40), drinkLine(11, 9, 1, 3, null)));
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                volume(1, 50, TipoMovimentoVolume.VENDA, -120, 11)));
        when(bottles.findIdProduto(50)).thenReturn(Optional.of(4));
        UnidadeBebida vodkaBottle = lockedBottle(50, 380, StatusBebida.ABERTO);

        service.registrar(10, request("PIX", "40.00", item(11, 2, "40.00", true)));

        assertEquals(460, vodkaBottle.getMlAtual());
        verify(ledgerWriter).registrarVolume(vodkaBottle, TipoMovimentoVolume.CANCELAMENTO, 80, 380, 11, 10, 3);
        assertEquals(7, ice.getQtdUnidade());
        verify(ledgerWriter).registrarEstoque(ice, TipoMovimentoEstoque.DEVOLUCAO, 2, 5, 10, 3);
        // O drink em si não tem estoque: nenhum movimento para ele, e o produto 4 não recebe unidade.
        verify(ledgerWriter, never()).registrarEstoque(eq(copao), any(), anyInt(), anyInt(), any(), any());
        verify(products, never()).findById(4);
    }

    @Test
    void repeatedDrinkReturnRespectsWhatWasSoldAndWhatWasAlreadyGivenBack() {
        Produto copao = product(11, CategoriaBebida.DRINK, 0);
        sold(copao, 3);
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of(drinkLine(11, 4, 1, 3, 40)));
        // A primeira devolução (2 drinks) já devolveu 80 ml à garrafa 50.
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                volume(1, 50, TipoMovimentoVolume.VENDA, -120, 11),
                volume(2, 50, TipoMovimentoVolume.CANCELAMENTO, 80, 11)));
        when(bottles.findIdProduto(50)).thenReturn(Optional.of(4));
        List<Object[]> earlier = new ArrayList<>();
        earlier.add(new Object[]{11, 2L});
        when(returns.quantidadesDevolvidas(10)).thenReturn(earlier);
        UnidadeBebida vodkaBottle = lockedBottle(50, 460, StatusBebida.ABERTO);

        // Acima do vendido (2 + 2 > 3): 409 e nada gravado.
        assertStatus(HttpStatus.CONFLICT,
                () -> service.registrar(10, request("PIX", "40.00", item(11, 2, "40.00", true))));
        nothingWasWritten();

        // O último drink volta exatamente 40 ml.
        service.registrar(10, request("PIX", "20.00", item(11, 1, "20.00", true)));
        assertEquals(500, vodkaBottle.getMlAtual());
        verify(ledgerWriter).registrarVolume(vodkaBottle, TipoMovimentoVolume.CANCELAMENTO, 40, 460, 11, 10, 3);
    }

    @Test
    void twoDrinksSharingAnIngredientEachGetBackOnlyTheirOwnMl() {
        // Drink A (11): 40 ml de gin (4) + 100 ml de tônica (6). Drink B (12): 60 ml de gin.
        // Gin: A tirou 30 ml da garrafa 50 (esgotou) e 10 ml da 51; B tirou 60 ml da 51. Tônica: garrafa 60.
        Produto drinkA = product(11, CategoriaBebida.DRINK, 0);
        Produto drinkB = product(12, CategoriaBebida.DRINK, 0);
        sold(drinkA, 1, drinkB, 1);
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of(
                drinkLine(11, 4, 1, 1, 40), drinkLine(11, 6, 1, 1, 100), drinkLine(12, 4, 1, 1, 60)));
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                volume(1, 50, TipoMovimentoVolume.VENDA, -30, 11),
                volume(2, 51, TipoMovimentoVolume.ABERTURA, 0, 11),
                volume(3, 51, TipoMovimentoVolume.VENDA, -10, 11),
                volume(4, 60, TipoMovimentoVolume.VENDA, -100, 11),
                volume(5, 51, TipoMovimentoVolume.VENDA, -60, 12)));
        when(bottles.findIdProduto(50)).thenReturn(Optional.of(4));
        when(bottles.findIdProduto(51)).thenReturn(Optional.of(4));
        when(bottles.findIdProduto(60)).thenReturn(Optional.of(6));
        UnidadeBebida gin1 = lockedBottle(50, 0, StatusBebida.ESGOTADA);
        UnidadeBebida gin2 = lockedBottle(51, 930, StatusBebida.ABERTO);
        UnidadeBebida tonic = lockedBottle(60, 1900, StatusBebida.ABERTO);

        // Devolve 1 do A: exatamente 40 ml de gin (30 + 10, nas garrafas de onde saiu) e 100 ml de tônica.
        service.registrar(10, request("PIX", "20.00", item(11, 1, "20.00", true)));

        assertEquals(30, gin1.getMlAtual());
        assertEquals(StatusBebida.ABERTO, gin1.getStatus());
        assertEquals(940, gin2.getMlAtual());
        assertEquals(2000, tonic.getMlAtual());
        verify(ledgerWriter).registrarVolume(gin1, TipoMovimentoVolume.CANCELAMENTO, 30, 0, 11, 10, 3);
        verify(ledgerWriter).registrarVolume(gin2, TipoMovimentoVolume.CANCELAMENTO, 10, 930, 11, 10, 3);
        verify(ledgerWriter).registrarVolume(tonic, TipoMovimentoVolume.CANCELAMENTO, 100, 1900, 11, 10, 3);
        verify(ledgerWriter, never()).registrarVolume(any(), any(), anyInt(), anyInt(), eq(12), any(), any());

        // Devolve 1 do B: exatamente 60 ml de gin, só da garrafa que o B usou; o consumo do A não conta.
        service.registrar(10, request("PIX", "20.00", item(12, 1, "20.00", true)));

        assertEquals(1000, gin2.getMlAtual());
        assertEquals(30, gin1.getMlAtual());
        assertEquals(2000, tonic.getMlAtual());
        verify(ledgerWriter).registrarVolume(gin2, TipoMovimentoVolume.CANCELAMENTO, 60, 940, 12, 10, 3);
        verify(ledgerWriter, times(4)).registrarVolume(any(), any(), anyInt(), anyInt(), any(), any(), any());
    }

    @Test
    void returnUsesTheCompositionRecordedOnTheSaleEvenIfTheDrinkChangedLater() {
        // Na venda: 40 ml de vodka por drink. Depois, o cadastro mudou (garrafa de 750 ml, drink com 60 ml e
        // sem gelo): a devolução não lê tbl_combo nem o volume atual; usa só evento_combo_item e o livro.
        Produto copao = product(11, CategoriaBebida.DRINK, 0);
        Produto vodka = product(4, CategoriaBebida.BEBIDA_UNIDADE, 5);
        vodka.setVolumeMl(750);
        Produto ice = product(9, CategoriaBebida.DIVERSOS, 5);
        sold(copao, 2);
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of(
                drinkLine(11, 4, 1, 2, 40), drinkLine(11, 9, 1, 2, null)));
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                volume(1, 50, TipoMovimentoVolume.VENDA, -80, 11)));
        when(bottles.findIdProduto(50)).thenReturn(Optional.of(4));
        UnidadeBebida vodkaBottle = lockedBottle(50, 100, StatusBebida.ABERTO);

        service.registrar(10, request("PIX", "20.00", item(11, 1, "20.00", true)));

        assertEquals(140, vodkaBottle.getMlAtual());
        verify(ledgerWriter).registrarVolume(vodkaBottle, TipoMovimentoVolume.CANCELAMENTO, 40, 100, 11, 10, 3);
        assertEquals(6, ice.getQtdUnidade());
        assertEquals(5, vodka.getQtdUnidade());
    }

    @Test
    void drinkReturnedWithoutGoingBackToStockTouchesNothing() {
        sold(product(11, CategoriaBebida.DRINK, 0), 2);

        service.registrar(10, request("PIX", "20.00", item(11, 1, "20.00", false)));

        verifyNoInteractions(ledgerWriter, comboSnapshots);
        verify(em, never()).find(eq(UnidadeBebida.class), any(), any(LockModeType.class));
        verify(bottles, never()).findIdProduto(any());
        assertEquals(1, saved.size());
    }

    @Test
    void oldDrinkSaleWithoutRecordedCompositionCannotGoBackToStock() {
        sold(product(11, CategoriaBebida.DRINK, 0), 1);
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of());   // vendido antes da Etapa 3

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrar(10, request("PIX", "20.00", item(11, 1, "20.00", true))));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains("composição do drink 11"), e.getReason());
        assertTrue(e.getReason().contains("retornaEstoque=false"), e.getReason());
        nothingWasWritten();
    }

    @Test
    void doseInUnitsInsideADrinkGoesBackLikeADoseInACombo() {
        // 2 Copões com 1 dose (7, 50 ml) cada: a venda gravou a dose como produto vendido no livro.
        Produto copao = product(11, CategoriaBebida.DRINK, 0);
        product(7, CategoriaBebida.BEBIDA_FRACIONADA, 0);
        sold(copao, 2);
        when(comboSnapshots.findByIdEvento(10)).thenReturn(List.of(drinkLine(11, 7, 1, 2, null)));
        when(volumeLedger.findByIdEventoOrderByIdAsc(10)).thenReturn(List.of(
                volume(1, 70, TipoMovimentoVolume.VENDA, -100, 7)));
        UnidadeBebida whiskyBottle = lockedBottle(70, 200, StatusBebida.ABERTO);

        service.registrar(10, request("PIX", "20.00", item(11, 1, "20.00", true)));

        assertEquals(250, whiskyBottle.getMlAtual());
        verify(ledgerWriter).registrarVolume(whiskyBottle, TipoMovimentoVolume.CANCELAMENTO, 50, 200, 7, 10, 3);
        verify(ledgerWriter, never()).registrarEstoque(any(), any(), anyInt(), anyInt(), any(), any());
    }

    @Test
    void mlAllocationPerIngredientOnlyLooksAtThatDrinkAndThatIngredient() {
        Map<Integer, Integer> productOfBottle = Map.of(50, 4, 51, 4, 60, 6, 70, 4);
        List<MovimentoVolume> ledger = List.of(
                volume(1, 50, TipoMovimentoVolume.VENDA, -30, 11),     // drink 11, gin
                volume(2, 51, TipoMovimentoVolume.VENDA, -10, 11),     // drink 11, gin (garrafa seguinte)
                volume(3, 60, TipoMovimentoVolume.VENDA, -100, 11),    // drink 11, tônica
                volume(4, 51, TipoMovimentoVolume.VENDA, -60, 12),     // drink 12, gin
                volume(5, 70, TipoMovimentoVolume.VENDA, -50, 30));    // dose avulsa de gin

        // Garrafas misturadas: devolve primeiro a usada por último pelo drink.
        assertEquals(Map.of(51, 10, 50, 30),
                DevolucaoParcialService.alocarMlIngrediente(ledger, 11, 4, productOfBottle, 40));
        assertEquals(Map.of(51, 10),
                DevolucaoParcialService.alocarMlIngrediente(ledger, 11, 4, productOfBottle, 10));
        assertEquals(Map.of(51, 60),
                DevolucaoParcialService.alocarMlIngrediente(ledger, 12, 4, productOfBottle, 60));
        assertEquals(Map.of(60, 100),
                DevolucaoParcialService.alocarMlIngrediente(ledger, 11, 6, productOfBottle, 100));
        assertEquals(Map.of(), DevolucaoParcialService.alocarMlIngrediente(ledger, 11, 4, productOfBottle, 0));

        // Falta de saldo: o drink 11 só tirou 40 ml de gin (os 60 do drink 12 e a dose avulsa não contam).
        assertThrows(IllegalStateException.class,
                () -> DevolucaoParcialService.alocarMlIngrediente(ledger, 11, 4, productOfBottle, 41));
        assertThrows(IllegalStateException.class,
                () -> DevolucaoParcialService.alocarMlIngrediente(ledger, 11, 9, productOfBottle, 1));

        // Devolução anterior: 10 ml já voltaram à garrafa 51 pelo drink 11; sobram 30 ml na 50.
        List<MovimentoVolume> afterReturn = new ArrayList<>(ledger);
        afterReturn.add(volume(6, 51, TipoMovimentoVolume.CANCELAMENTO, 10, 11));
        assertEquals(Map.of(50, 30),
                DevolucaoParcialService.alocarMlIngrediente(afterReturn, 11, 4, productOfBottle, 30));
        assertThrows(IllegalStateException.class,
                () -> DevolucaoParcialService.alocarMlIngrediente(afterReturn, 11, 4, productOfBottle, 31));
        // A devolução do drink 11 não reduz o que o drink 12 pode devolver.
        assertEquals(Map.of(51, 60),
                DevolucaoParcialService.alocarMlIngrediente(afterReturn, 12, 4, productOfBottle, 60));
    }
}
