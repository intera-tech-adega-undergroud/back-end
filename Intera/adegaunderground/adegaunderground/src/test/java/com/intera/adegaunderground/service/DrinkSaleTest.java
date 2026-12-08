package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.VendaDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Etapa 3: venda de DRINK pela composição (tbl_combo). Linha em ml consome das garrafas do ingrediente com o
 * drink como produto vendido no livro de volume; linha em unidades baixa o componente normalmente; a composição
 * vendida é gravada em evento_combo_item.
 */
class DrinkSaleTest {
    private EventoService service;
    private ProdutoRepository products;
    private UnidadeBebidaRepository bottles;
    private ComboRepository combos;
    private ItemEventoRepository saleItems;
    private EventoComboItemRepository snapshots;
    private EventoRepository events;
    private EntityManager em;
    private MovimentacaoEstoqueService ledger;
    private EstoqueNotifier notifier;

    // Seed parecido com o real: Vodka 4 (1000 ml), energético 6 (2000 ml), gelo 9, Copão 11.
    private Produto vodka;
    private Produto energy;
    private Produto ice;
    private Produto copao;

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        notifier = mock(EstoqueNotifier.class);
        service = new EventoService(notifier);
        events = mock(EventoRepository.class);
        products = mock(ProdutoRepository.class);
        bottles = mock(UnidadeBebidaRepository.class);
        combos = mock(ComboRepository.class);
        saleItems = mock(ItemEventoRepository.class);
        snapshots = mock(EventoComboItemRepository.class);
        em = mock(EntityManager.class);
        ledger = mock(MovimentacaoEstoqueService.class);
        FuncionarioRepository employees = mock(FuncionarioRepository.class);
        ReflectionTestUtils.setField(service, "promocaoAplicador", mock(PromocaoAplicador.class));
        ReflectionTestUtils.setField(service, "eventoComboItemRepository", snapshots);
        ReflectionTestUtils.setField(service, "eventoRepository", events);
        ReflectionTestUtils.setField(service, "produtoRepository", products);
        ReflectionTestUtils.setField(service, "itemEventoRepository", saleItems);
        ReflectionTestUtils.setField(service, "comboRepository", combos);
        ReflectionTestUtils.setField(service, "unidadeBebidaRepository", bottles);
        ReflectionTestUtils.setField(service, "funcionarioRepository", employees);
        ReflectionTestUtils.setField(service, "formaPagamentoRepository", mock(FormaPagamentoRepository.class));
        ReflectionTestUtils.setField(service, "eventoPagamentoRepository", mock(EventoPagamentoRepository.class));
        ReflectionTestUtils.setField(service, "entityManager", em);
        ReflectionTestUtils.setField(service, "movimentacaoEstoqueService", ledger);
        CaixaService cashRegisters = mock(CaixaService.class);
        ReflectionTestUtils.setField(service, "caixaService", cashRegisters);
        Caixa openRegister = new Caixa();
        openRegister.setIdCaixa(5);
        when(cashRegisters.exigirCaixaAberto(5)).thenReturn(openRegister);
        Funcionario operator = new Funcionario();
        operator.setIdFuncionario(1);
        when(employees.findByEmail("operador@adega.com")).thenReturn(Optional.of(operator));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operador@adega.com", null, List.of(new SimpleGrantedAuthority(PermissaoCodigo.VENDAS_REGISTRAR))));
        when(events.save(any(Evento.class))).thenAnswer(i -> {
            Evento e = i.getArgument(0);
            e.setIdEvento(77);
            return e;
        });
        when(saleItems.saveAndFlush(any(ItemEvento.class))).thenAnswer(i -> i.getArgument(0));
        when(bottles.save(any(UnidadeBebida.class))).thenAnswer(i -> i.getArgument(0));
        when(bottles.findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(anyInt(), eq(StatusBebida.ABERTO)))
                .thenReturn(Optional.empty());
        when(bottles.findFirstByProduto_IdProdutoAndStatusAndMlAtualGreaterThanOrderByIdUnidadeBebidaAsc(
                anyInt(), eq(StatusBebida.FECHADO), eq(0))).thenReturn(Optional.empty());

        vodka = product(4, CategoriaBebida.BEBIDA_UNIDADE, 5, 1000, "100.00");
        energy = product(6, CategoriaBebida.BEBIDA_UNIDADE, 3, 2000, "12.00");
        ice = product(9, CategoriaBebida.DIVERSOS, 10, 0, "1.25");
        copao = product(11, CategoriaBebida.DRINK, null, null, null);
        // Drink não tem saldo nem mínimo próprios; o produtoPai antigo do seed (vodka) não é mais usado na venda.
        copao.setQtdUnidade(null);
        copao.setQtdMinimo(null);
        copao.setProdutoPai(vodka);
        copao.setNome("Copão");
    }

    private VendaDTO sale(String items) {
        return JsonMapper.builder().build().readValue("""
                {"idCaixa":5,"formaPagamento":"PIX","pago":true,"itens":%s}
                """.formatted(items), VendaDTO.class);
    }

    private Produto product(int id, CategoriaBebida type, Integer stock, Integer volumeMl, String cost) {
        Categoria category = new Categoria();
        category.setCategoria(type);
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome("Produto " + id);
        p.setCategoria(category);
        p.setPreco(new BigDecimal("20.00"));
        p.setQtdUnidade(stock);
        p.setQtdMinimo(0);
        p.setVolumeMl(volumeMl);
        p.setCustoUnitario(cost == null ? null : new BigDecimal(cost));
        when(products.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    private static Combo ml(Produto drink, Produto bottle, int ml) {
        Combo c = units(drink, bottle, 1);
        c.setQuantidadeMl(ml);
        return c;
    }

    private static Combo units(Produto drink, Produto component, int quantity) {
        Combo c = new Combo();
        c.setProdutoPai(drink);
        c.setProdutoFilho(component);
        c.setQuantidade(quantity);
        return c;
    }

    private UnidadeBebida openBottle(Produto product, int id, int current) {
        UnidadeBebida u = new UnidadeBebida();
        u.setIdUnidadeBebida(id);
        u.setProduto(product);
        u.setStatus(StatusBebida.ABERTO);
        u.setMlInicial(product.getVolumeMl());
        u.setMlAtual(current);
        when(bottles.findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(product.getIdProduto(),
                StatusBebida.ABERTO)).thenReturn(Optional.of(u));
        return u;
    }

    /** Copão: 40 ml de vodka + 100 ml de energético + 1 gelo (fora de ordem de id, de propósito). */
    private void copaoComposition() {
        when(combos.findByProdutoPai(copao)).thenReturn(List.of(
                units(copao, ice, 1), ml(copao, energy, 100), ml(copao, vodka, 40)));
    }

    @SuppressWarnings("unchecked")
    private List<EventoComboItem> savedSnapshot() {
        ArgumentCaptor<List<EventoComboItem>> captor = ArgumentCaptor.forClass(List.class);
        verify(snapshots).saveAll(captor.capture());
        return new ArrayList<>(captor.getValue());
    }

    private ItemEvento savedItem() {
        ArgumentCaptor<ItemEvento> captor = ArgumentCaptor.forClass(ItemEvento.class);
        verify(saleItems).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    private void assertNothingWritten() {
        verify(events, never()).save(any());
        verify(products, never()).save(any());
        verify(bottles, never()).save(any());
        verifyNoInteractions(ledger, snapshots);
    }

    // ---- a) venda pela composição ----

    @Test
    void twoCopaosTakeMlFromEachBottleAndUnitsOfIceAndRecordTheComposition() {
        copaoComposition();
        UnidadeBebida vodkaBottle = openBottle(vodka, 50, 500);
        UnidadeBebida energyBottle = openBottle(energy, 60, 1000);

        service.salvarVenda(sale("[{\"idProduto\":11,\"quantidade\":2}]"));

        // 2 × 40 ml de vodka, 2 × 100 ml de energético, 2 gelos.
        assertEquals(420, vodkaBottle.getMlAtual());
        assertEquals(800, energyBottle.getMlAtual());
        assertEquals(8, ice.getQtdUnidade());
        // Garrafas não foram abertas: saldo em unidades da vodka e do energético não muda.
        assertEquals(5, vodka.getQtdUnidade());
        assertEquals(3, energy.getQtdUnidade());
        // Livro: o drink é o produto vendido; ingredientes em ordem crescente de id.
        InOrder order = inOrder(ledger);
        order.verify(ledger).registrarVolume(vodkaBottle, TipoMovimentoVolume.VENDA, -80, 500, 11, 77, 1);
        order.verify(ledger).registrarVolume(energyBottle, TipoMovimentoVolume.VENDA, -200, 1000, 11, 77, 1);
        order.verify(ledger).registrarEstoque(ice, TipoMovimentoEstoque.VENDA, -2, 10, 77, 1);
        // O drink não tem baixa própria.
        verify(ledger, never()).registrarEstoque(eq(copao), any(), anyInt(), anyInt(), any(), any());
        assertNull(copao.getQtdUnidade());

        List<EventoComboItem> snapshot = savedSnapshot();
        assertEquals(3, snapshot.size());
        assertLine(snapshot.get(0), 4, 1, 2, 40);
        assertLine(snapshot.get(1), 6, 1, 2, 100);
        assertLine(snapshot.get(2), 9, 1, 2, null);
        // Item do drink vai ao banco antes da composição (FK).
        InOrder writes = inOrder(saleItems, snapshots);
        writes.verify(saleItems).saveAndFlush(any(ItemEvento.class));
        writes.verify(snapshots).saveAll(anyList());
        assertEquals(2, savedItem().getQuantidade());
    }

    private static void assertLine(EventoComboItem line, int component, int perDrink, int total, Integer ml) {
        assertEquals(77, line.getIdEvento());
        assertEquals(11, line.getIdCombo());
        assertEquals(component, line.getIdComponente());
        assertEquals(perDrink, line.getQuantidadePorCombo());
        assertEquals(total, line.getQuantidadeTotal());
        assertEquals(ml, line.getQuantidadeMl());
    }

    @Test
    void drinkAndAllIngredientsAreLockedInAscendingIdOrder() {
        copaoComposition();
        openBottle(vodka, 50, 500);
        openBottle(energy, 60, 1000);

        service.salvarVenda(sale("[{\"idProduto\":11,\"quantidade\":1}]"));

        InOrder locks = inOrder(em);
        locks.verify(em).refresh(vodka, LockModeType.PESSIMISTIC_WRITE);
        locks.verify(em).refresh(energy, LockModeType.PESSIMISTIC_WRITE);
        locks.verify(em).refresh(ice, LockModeType.PESSIMISTIC_WRITE);
        locks.verify(em).refresh(copao, LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    void stockAlertOnlyChecksTheIngredientsThatWereTouched() {
        copaoComposition();
        openBottle(vodka, 50, 500);
        openBottle(energy, 60, 1000);
        ice.setQtdMinimo(9);
        vodka.setQtdMinimo(10);   // abaixo do mínimo, mas nenhuma garrafa foi aberta nesta venda

        service.salvarVenda(sale("[{\"idProduto\":11,\"quantidade\":2}]"));

        verify(notifier).notificarObservers(ice);
        verify(notifier, never()).notificarObservers(vodka);
        verify(notifier, never()).notificarObservers(copao);
    }

    // ---- b) drink sem composição ----

    @Test
    void drinkWithoutCompositionIsABadRequestAndNothingIsWritten() {
        when(combos.findByProdutoPai(copao)).thenReturn(List.of());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.salvarVenda(sale("[{\"idProduto\":11,\"quantidade\":1}]")));

        assertTrue(e.getMessage().startsWith("Drink sem composição cadastrada"), e.getMessage());
        assertTrue(e.getMessage().contains("\"Copão\" (id 11)"), e.getMessage());
        assertNothingWritten();
        verifyNoInteractions(saleItems);
    }

    // ---- c) consumo que atravessa duas garrafas ----

    @Test
    void mlLineCrossesIntoTheNextBottleOfTheSameIngredient() {
        when(combos.findByProdutoPai(copao)).thenReturn(List.of(ml(copao, vodka, 40)));
        UnidadeBebida nearlyEmpty = new UnidadeBebida();
        nearlyEmpty.setIdUnidadeBebida(50);
        nearlyEmpty.setStatus(StatusBebida.ABERTO);
        nearlyEmpty.setMlInicial(1000);
        nearlyEmpty.setMlAtual(30);
        UnidadeBebida sealed = new UnidadeBebida();
        sealed.setIdUnidadeBebida(51);
        sealed.setStatus(StatusBebida.FECHADO);
        sealed.setMlInicial(1000);
        sealed.setMlAtual(1000);
        when(bottles.findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(4, StatusBebida.ABERTO))
                .thenReturn(Optional.of(nearlyEmpty), Optional.empty());
        when(bottles.findFirstByProduto_IdProdutoAndStatusAndMlAtualGreaterThanOrderByIdUnidadeBebidaAsc(
                4, StatusBebida.FECHADO, 0)).thenReturn(Optional.of(sealed));

        service.salvarVenda(sale("[{\"idProduto\":11,\"quantidade\":1}]"));

        assertEquals(0, nearlyEmpty.getMlAtual());
        assertEquals(StatusBebida.ESGOTADA, nearlyEmpty.getStatus());
        assertEquals(StatusBebida.ABERTO, sealed.getStatus());
        assertEquals(990, sealed.getMlAtual());
        assertEquals(4, vodka.getQtdUnidade());
        verify(ledger).registrarVolume(nearlyEmpty, TipoMovimentoVolume.VENDA, -30, 30, 11, 77, 1);
        verify(ledger).registrarVolume(sealed, TipoMovimentoVolume.VENDA, -10, 1000, 11, 77, 1);
        verify(ledger).registrarEstoque(vodka, TipoMovimentoEstoque.ABERTURA_GARRAFA, -1, 5, 77, 1);
        assertLine(savedSnapshot().get(0), 4, 1, 1, 40);
    }

    // ---- d) ingrediente excluído ----

    @Test
    void drinkWithADeletedIngredientIsABadRequestAndNothingIsWritten() {
        copaoComposition();
        energy.setNome("Energético");
        energy.setAtivo(false);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.salvarVenda(sale("[{\"idProduto\":11,\"quantidade\":1}]")));

        assertTrue(e.getMessage().contains("drink \"Copão\" (id 11)"), e.getMessage());
        assertTrue(e.getMessage().contains("\"Energético\" (id 6)"), e.getMessage());
        assertNothingWritten();
    }

    // ---- e) custo congelado ----

    @Test
    void frozenCostWithoutManualCostIsTheSumOfTheComposition() {
        copaoComposition();
        openBottle(vodka, 50, 500);
        openBottle(energy, 60, 1000);

        service.salvarVenda(sale("[{\"idProduto\":11,\"quantidade\":2}]"));

        // 100,00 × 40/1000 = 4,00; 12,00 × 100/2000 = 0,60; gelo 1,25 × 1 ⇒ 5,85 por drink.
        assertEquals(new BigDecimal("5.85"), savedItem().getCustoUnitario());
    }

    @Test
    void frozenCostWithManualCostUsesTheManualCost() {
        copaoComposition();
        openBottle(vodka, 50, 500);
        openBottle(energy, 60, 1000);
        copao.setCustoUnitario(new BigDecimal("3.5"));

        service.salvarVenda(sale("[{\"idProduto\":11,\"quantidade\":1}]"));

        assertEquals(new BigDecimal("3.50"), savedItem().getCustoUnitario());
    }

    // ---- dose em unidades dentro do drink ----

    @Test
    void doseInUnitsInsideADrinkUsesTheNormalDosePath() {
        Produto whisky = product(5, CategoriaBebida.BEBIDA_UNIDADE, 2, 1000, "100.00");
        Produto dose = product(7, CategoriaBebida.BEBIDA_FRACIONADA, 0, 50, null);
        dose.setProdutoPai(whisky);
        when(combos.findByProdutoPai(copao)).thenReturn(List.of(units(copao, dose, 1)));
        UnidadeBebida whiskyBottle = openBottle(whisky, 70, 300);

        service.salvarVenda(sale("[{\"idProduto\":11,\"quantidade\":2}]"));

        assertEquals(200, whiskyBottle.getMlAtual());
        // Mesmo caminho da dose dentro de combo: o livro guarda a dose como produto vendido.
        verify(ledger).registrarVolume(whiskyBottle, TipoMovimentoVolume.VENDA, -100, 300, 7, 77, 1);
        assertLine(savedSnapshot().get(0), 7, 1, 2, null);
    }
}
