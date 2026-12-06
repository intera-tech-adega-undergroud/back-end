package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.VendaDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.*;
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
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

/** D-Q (item 16) e item 15 na venda: promoção escolhida no servidor e composição do combo gravada. */
class SalePromotionTest {
    private EventoService service;
    private EventoRepository events;
    private ProdutoRepository products;
    private ItemEventoRepository items;
    private ComboRepository combos;
    private PromocaoRepository promotions;
    private EventoComboItemRepository comboSnapshots;
    private MovimentacaoEstoqueService ledger;

    private Produto beer;
    private Produto chips;

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        service = new EventoService(mock(EstoqueNotifier.class));
        events = mock(EventoRepository.class);
        products = mock(ProdutoRepository.class);
        items = mock(ItemEventoRepository.class);
        combos = mock(ComboRepository.class);
        promotions = mock(PromocaoRepository.class);
        comboSnapshots = mock(EventoComboItemRepository.class);
        ledger = mock(MovimentacaoEstoqueService.class);
        FuncionarioRepository employees = mock(FuncionarioRepository.class);
        FormaPagamentoRepository methods = mock(FormaPagamentoRepository.class);
        ReflectionTestUtils.setField(service, "eventoRepository", events);
        ReflectionTestUtils.setField(service, "produtoRepository", products);
        ReflectionTestUtils.setField(service, "itemEventoRepository", items);
        ReflectionTestUtils.setField(service, "comboRepository", combos);
        ReflectionTestUtils.setField(service, "funcionarioRepository", employees);
        ReflectionTestUtils.setField(service, "formaPagamentoRepository", methods);
        ReflectionTestUtils.setField(service, "eventoPagamentoRepository", mock(EventoPagamentoRepository.class));
        ReflectionTestUtils.setField(service, "entityManager", mock(jakarta.persistence.EntityManager.class));
        ReflectionTestUtils.setField(service, "movimentacaoEstoqueService", ledger);
        ReflectionTestUtils.setField(service, "promocaoAplicador", new PromocaoAplicador(promotions,
                new BeneficiosPromocao(List.of(new PercentualBeneficio(), new ValorBeneficio()))));
        ReflectionTestUtils.setField(service, "eventoComboItemRepository", comboSnapshots);
        CaixaService registers = mock(CaixaService.class);
        ReflectionTestUtils.setField(service, "caixaService", registers);
        Caixa open = new Caixa();
        open.setIdCaixa(5);
        when(registers.exigirCaixaAberto(5)).thenReturn(open);
        when(methods.findByCodigoAndAtivoTrue(any())).thenReturn(Optional.empty());
        Funcionario operator = new Funcionario();
        operator.setIdFuncionario(1);
        when(employees.findByEmail("operador@adega.com")).thenReturn(Optional.of(operator));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operador@adega.com", null, List.of(new SimpleGrantedAuthority(PermissaoCodigo.VENDAS_REGISTRAR),
                new SimpleGrantedAuthority(PermissaoCodigo.VENDAS_DESCONTO))));
        when(events.save(any(Evento.class))).thenAnswer(i -> {
            Evento e = i.getArgument(0);
            e.setIdEvento(50);
            return e;
        });
        when(promotions.vigentesPara(anyCollection(), anyCollection(), any())).thenReturn(List.of());

        beer = product(1, "Cerveja", "9.99", 1, CategoriaBebida.BEBIDA_UNIDADE);
        chips = product(2, "Batata", "5.00", 2, CategoriaBebida.DIVERSOS);
    }

    private Produto product(int id, String name, String price, int idCategory, CategoriaBebida type) {
        Categoria c = new Categoria();
        ReflectionTestUtils.setField(c, "idCategoria", idCategory);
        c.setCategoria(type);
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome(name);
        p.setCategoria(c);
        p.setPreco(new BigDecimal(price));
        p.setQtdUnidade(100);
        p.setQtdMinimo(0);
        p.setAtivo(true);
        when(products.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    private static Promocao promo(int id, AlvoPromocao target, Produto product, Categoria category, String type,
                                  String value) {
        Promocao p = new Promocao();
        p.setIdPromocao(id);
        p.setNome("Promo " + id);
        p.setAlvo(target);
        p.setProduto(product);
        p.setCategoria(category);
        p.setTipoBeneficio(type);
        p.setValor(new BigDecimal(value));
        p.setInicioVigencia(LocalDateTime.now().minusDays(1));
        p.setFimVigencia(LocalDateTime.now().plusDays(1));
        p.setAtivo(true);
        return p;
    }

    private void vigentes(Promocao... list) {
        when(promotions.vigentesPara(anyCollection(), anyCollection(), any())).thenReturn(List.of(list));
    }

    private VendaDTO sale(String entries, String discount) {
        return JsonMapper.builder().build().readValue("""
                {"idCaixa":5,"formaPagamento":"PIX","pago":true,"itens":%s%s}
                """.formatted(entries, discount), VendaDTO.class);
    }

    private List<ItemEvento> savedItems() {
        ArgumentCaptor<ItemEvento> captor = ArgumentCaptor.forClass(ItemEvento.class);
        verify(items, atLeast(0)).save(captor.capture());
        ArgumentCaptor<ItemEvento> flushed = ArgumentCaptor.forClass(ItemEvento.class);
        verify(items, atLeast(0)).saveAndFlush(flushed.capture());
        List<ItemEvento> all = new java.util.ArrayList<>(captor.getAllValues());
        all.addAll(flushed.getAllValues());
        all.sort(Comparator.comparing(i -> i.getProduto().getIdProduto()));
        return all;
    }

    @Test
    void percentPromotionIsRoundedPerUnitAndRecordedOnTheItem() {
        Promocao tenPercent = promo(3, AlvoPromocao.PRODUTO, beer, null, "PERCENTUAL", "10");
        vigentes(tenPercent);

        Evento e = service.salvarVenda(sale("[{\"idProduto\":1,\"quantidade\":3},{\"idProduto\":2,\"quantidade\":2}]", ""));

        List<ItemEvento> saved = savedItems();
        ItemEvento beerItem = saved.get(0);
        // 10% de 9,99 = 0,999 → 1,00 por unidade; unitário 8,99; linha 3 × 8,99 = 26,97; desconto 3,00.
        assertEquals(new BigDecimal("9.99"), beerItem.getPrecoCheio());
        assertEquals(new BigDecimal("8.99"), beerItem.getPrecoUnitario());
        assertEquals(new BigDecimal("26.97"), beerItem.getSubtotalItem());
        assertEquals(new BigDecimal("3.00"), beerItem.getDescontoPromocao());
        assertSame(tenPercent, beerItem.getPromocao());
        // Item sem promoção: cheio = unitário, desconto 0, sem promoção.
        ItemEvento chipsItem = saved.get(1);
        assertEquals(new BigDecimal("5.00"), chipsItem.getPrecoCheio());
        assertEquals(new BigDecimal("5.00"), chipsItem.getPrecoUnitario());
        assertEquals(new BigDecimal("10.00"), chipsItem.getSubtotalItem());
        assertEquals(0, BigDecimal.ZERO.compareTo(chipsItem.getDescontoPromocao()));
        assertNull(chipsItem.getPromocao());
        // Subtotal = soma dos subtotais dos itens; sem desconto manual, total = subtotal.
        assertEquals(new BigDecimal("36.97"), e.getSubtotal());
        assertEquals(new BigDecimal("36.97"), e.getTotal());
    }

    @Test
    void manualDiscountAppliesOnThePromotionalSubtotalWithTheSameCeiling() {
        vigentes(promo(3, AlvoPromocao.PRODUTO, beer, null, "VALOR", "2.00"));

        // 2 × (9,99 − 2,00) = 15,98; 10% manual = 1,60; total 14,38.
        Evento e = service.salvarVenda(sale("[{\"idProduto\":1,\"quantidade\":2}]",
                ",\"descontoTipo\":\"PERCENTUAL\",\"descontoValor\":10"));
        assertEquals(new BigDecimal("15.98"), e.getSubtotal());
        assertEquals(new BigDecimal("1.60"), e.getDescontoValor());
        assertEquals(new BigDecimal("14.38"), e.getTotal());

        // Teto: desconto em R$ acima do subtotal promocional é recusado, mesmo abaixo do subtotal cheio (19,98).
        assertThrows(IllegalArgumentException.class, () -> service.salvarVenda(sale(
                "[{\"idProduto\":1,\"quantidade\":2}]", ",\"descontoTipo\":\"VALOR\",\"descontoValor\":16.00")));
    }

    @Test
    void productPromotionBeatsCategoryAndValueDiscountNeverPassesThePrice() {
        Categoria chipsCategory = chips.getCategoria();
        Categoria beerCategory = beer.getCategoria();
        vigentes(promo(4, AlvoPromocao.CATEGORIA, null, beerCategory, "PERCENTUAL", "50"),   // mais desconto, perde
                promo(5, AlvoPromocao.PRODUTO, beer, null, "VALOR", "1.00"),
                promo(6, AlvoPromocao.CATEGORIA, null, chipsCategory, "VALOR", "7.00"));     // passa do preço

        Evento e = service.salvarVenda(sale("[{\"idProduto\":1,\"quantidade\":1},{\"idProduto\":2,\"quantidade\":1}]", ""));

        List<ItemEvento> saved = savedItems();
        assertEquals(5, saved.get(0).getPromocao().getIdPromocao());
        assertEquals(new BigDecimal("8.99"), saved.get(0).getPrecoUnitario());
        assertEquals(6, saved.get(1).getPromocao().getIdPromocao());
        assertEquals(new BigDecimal("0.00"), saved.get(1).getPrecoUnitario());
        assertEquals(new BigDecimal("5.00"), saved.get(1).getDescontoPromocao());
        assertEquals(new BigDecimal("8.99"), e.getTotal());
    }

    @Test
    void stockDeductionIsTheSameWithOrWithoutPromotion() {
        vigentes(promo(3, AlvoPromocao.PRODUTO, beer, null, "PERCENTUAL", "10"));

        Evento e = service.salvarVenda(sale("[{\"idProduto\":1,\"quantidade\":2}]", ""));

        // 2 × 8,99 (9,99 com 10% de promoção); a baixa de estoque não depende do preço.
        assertEquals(new BigDecimal("17.98"), e.getTotal());
        assertEquals(98, beer.getQtdUnidade());
        verify(ledger).registrarEstoque(beer, TipoMovimentoEstoque.VENDA, -2, 100, 50, 1);
    }

    @Test
    void promotionThatLeavesZeroTotalIsRejectedAndNothingIsSaved() {
        vigentes(promo(3, AlvoPromocao.PRODUTO, beer, null, "PERCENTUAL", "100"));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.salvarVenda(sale("[{\"idProduto\":1,\"quantidade\":2}]", "")));

        assertEquals("O total da venda deve ser maior que zero.", ex.getMessage());
        verifyNoInteractions(events, items, ledger);
        assertEquals(100, beer.getQtdUnidade());
    }

    @Test
    void comboSaleRecordsItsCompositionAfterTheComboItem() {
        Produto combo = product(3, "Combo churrasco", "30.00", 3, CategoriaBebida.COMBO);
        Produto ice = product(4, "Gelo", "8.00", 2, CategoriaBebida.DIVERSOS);
        Combo beers = new Combo();
        beers.setProdutoPai(combo);
        beers.setProdutoFilho(beer);
        beers.setQuantidade(4);
        Combo iceBag = new Combo();
        iceBag.setProdutoPai(combo);
        iceBag.setProdutoFilho(ice);
        iceBag.setQuantidade(1);
        when(combos.findByProdutoPai(combo)).thenReturn(List.of(beers, iceBag));
        // Combo é produto como outro: promoção do combo vale para o item do combo.
        vigentes(promo(7, AlvoPromocao.PRODUTO, combo, null, "VALOR", "5.00"));

        service.salvarVenda(sale("[{\"idProduto\":3,\"quantidade\":2}]", ""));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EventoComboItem>> captor = ArgumentCaptor.forClass(List.class);
        InOrder order = inOrder(items, comboSnapshots);
        order.verify(items).saveAndFlush(any(ItemEvento.class));
        order.verify(comboSnapshots).saveAll(captor.capture());
        List<EventoComboItem> snapshot = captor.getValue();
        assertEquals(2, snapshot.size());
        EventoComboItem first = snapshot.get(0);
        assertEquals(50, first.getIdEvento());
        assertEquals(3, first.getIdCombo());
        assertEquals(1, first.getIdComponente());
        assertEquals(4, first.getQuantidadePorCombo());
        assertEquals(8, first.getQuantidadeTotal());
        assertEquals(4, snapshot.get(1).getIdComponente());
        assertEquals(2, snapshot.get(1).getQuantidadeTotal());
        ItemEvento comboItem = savedItems().get(0);
        assertEquals(new BigDecimal("25.00"), comboItem.getPrecoUnitario());
        assertEquals(new BigDecimal("10.00"), comboItem.getDescontoPromocao());
        // Componentes baixados como antes.
        assertEquals(92, beer.getQtdUnidade());
        assertEquals(98, ice.getQtdUnidade());
    }

    @Test
    void saleWithoutComboDoesNotTouchTheCompositionTable() {
        service.salvarVenda(sale("[{\"idProduto\":1,\"quantidade\":1}]", ""));
        verifyNoInteractions(comboSnapshots);
        verify(items, never()).saveAndFlush(any());
    }
}
