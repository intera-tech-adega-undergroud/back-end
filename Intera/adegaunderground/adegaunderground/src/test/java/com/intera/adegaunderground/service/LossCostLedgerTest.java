package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.BaixaDrinkRequestDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Valor em R$ das perdas e amostras (migration 023): o MovimentacaoEstoqueService congela custo_total só em
 * PERDA e AMOSTRA, pelas regras de CustoItemVenda (unidade, dose manual ou derivada, ml proporcional da garrafa),
 * com HALF_UP para 2 casas no valor de cada linha. Sem custo confiável fica nulo; custo 0 cadastrado dá 0,00.
 */
class LossCostLedgerTest {
    private MovimentacaoEstoqueService ledger;
    private final List<MovimentoEstoque> stockRows = new ArrayList<>();
    private final List<MovimentoVolume> volumeRows = new ArrayList<>();

    @BeforeEach
    void setUp() {
        ledger = new MovimentacaoEstoqueService();
        MovimentoEstoqueRepository stock = mock(MovimentoEstoqueRepository.class);
        MovimentoVolumeRepository volume = mock(MovimentoVolumeRepository.class);
        when(stock.save(any(MovimentoEstoque.class))).thenAnswer(i -> {
            stockRows.add(i.getArgument(0));
            return i.getArgument(0);
        });
        when(volume.save(any(MovimentoVolume.class))).thenAnswer(i -> {
            volumeRows.add(i.getArgument(0));
            return i.getArgument(0);
        });
        ReflectionTestUtils.setField(ledger, "estoqueRepository", stock);
        ReflectionTestUtils.setField(ledger, "volumeRepository", volume);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static Produto product(int id, CategoriaBebida type, String cost, Integer volumeMl) {
        Categoria category = new Categoria();
        category.setCategoria(type);
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome("Produto " + id);
        p.setCategoria(category);
        p.setCustoUnitario(cost == null ? null : new BigDecimal(cost));
        p.setVolumeMl(volumeMl);
        return p;
    }

    private static UnidadeBebida bottleOf(Produto product) {
        UnidadeBebida u = new UnidadeBebida();
        u.setIdUnidadeBebida(50);
        u.setProduto(product);
        return u;
    }

    private BigDecimal stockLoss(Produto p, TipoMovimentoEstoque type, int delta) {
        return ledger.registrarEstoque(p, type, delta, 10, null, 1, "motivo").getCustoTotal();
    }

    private BigDecimal volumeLoss(UnidadeBebida u, TipoMovimentoVolume type, int mlDelta) {
        return ledger.registrarVolume(u, type, mlDelta, 1000, null, null, 1, "motivo").getCustoTotal();
    }

    // ---- unidade e dose ----

    @Test
    void unitLossIsTheCurrentCostTimesTheQuantity() {
        assertEquals(new BigDecimal("22.05"),
                stockLoss(product(7, CategoriaBebida.BEBIDA_UNIDADE, "7.35", 600), TipoMovimentoEstoque.PERDA, -3));
        assertEquals(new BigDecimal("5.00"),
                stockLoss(product(9, CategoriaBebida.DIVERSOS, "2.5", 0), TipoMovimentoEstoque.AMOSTRA, -2));
    }

    @Test
    void doseLossUsesTheManualCostOrTheCostDerivedFromTheBottle() {
        Produto whisky = product(5, CategoriaBebida.BEBIDA_UNIDADE, "89.90", 750);
        Produto manual = product(7, CategoriaBebida.BEBIDA_FRACIONADA, "3.2", 50);
        manual.setProdutoPai(whisky);
        Produto derived = product(8, CategoriaBebida.BEBIDA_FRACIONADA, null, 50);
        derived.setProdutoPai(whisky);

        assertEquals(new BigDecimal("6.40"), stockLoss(manual, TipoMovimentoEstoque.PERDA, -2));
        // 3 × 89,90 × 50 ÷ 750 = 17,98 (arredondando só no fim; 3 × 5,99 daria 17,97).
        assertEquals(new BigDecimal("17.98"), stockLoss(derived, TipoMovimentoEstoque.PERDA, -3));
    }

    // ---- ml ----

    @Test
    void mlLossIsTheBottleCostProportionalToTheMl() {
        assertEquals(new BigDecimal("4.50"), volumeLoss(
                bottleOf(product(4, CategoriaBebida.BEBIDA_UNIDADE, "100.00", 1000)), TipoMovimentoVolume.PERDA, -45));
        // 89,90 × 50 ÷ 750 = 5,9933… → 5,99
        assertEquals(new BigDecimal("5.99"), volumeLoss(
                bottleOf(product(5, CategoriaBebida.BEBIDA_UNIDADE, "89.90", 750)), TipoMovimentoVolume.AMOSTRA, -50));
        // 10,10 × 50 ÷ 1000 = 0,505 → HALF_UP → 0,51
        assertEquals(new BigDecimal("0.51"), volumeLoss(
                bottleOf(product(6, CategoriaBebida.BEBIDA_UNIDADE, "10.10", 1000)), TipoMovimentoVolume.PERDA, -50));
    }

    // ---- sem custo / custo zero ----

    @Test
    void missingCostGivesNullNeverZero() {
        assertNull(stockLoss(product(7, CategoriaBebida.BEBIDA_UNIDADE, null, 600), TipoMovimentoEstoque.PERDA, -1));
        Produto doseWithoutBottleCost = product(8, CategoriaBebida.BEBIDA_FRACIONADA, null, 50);
        doseWithoutBottleCost.setProdutoPai(product(5, CategoriaBebida.BEBIDA_UNIDADE, null, 750));
        assertNull(stockLoss(doseWithoutBottleCost, TipoMovimentoEstoque.AMOSTRA, -1));
        assertNull(stockLoss(product(8, CategoriaBebida.BEBIDA_FRACIONADA, null, 50), TipoMovimentoEstoque.PERDA, -1));
        assertNull(stockLoss(product(12, CategoriaBebida.COMBO, "30.00", 0), TipoMovimentoEstoque.PERDA, -1));

        assertNull(volumeLoss(bottleOf(product(4, CategoriaBebida.BEBIDA_UNIDADE, null, 1000)),
                TipoMovimentoVolume.PERDA, -40));
        assertNull(volumeLoss(bottleOf(product(4, CategoriaBebida.BEBIDA_UNIDADE, "100.00", 0)),
                TipoMovimentoVolume.PERDA, -40));
        assertNull(volumeLoss(bottleOf(product(4, CategoriaBebida.BEBIDA_UNIDADE, "100.00", null)),
                TipoMovimentoVolume.PERDA, -40));
        assertNull(volumeLoss(bottleOf(null), TipoMovimentoVolume.AMOSTRA, -40));
    }

    @Test
    void zeroRegisteredCostGivesZero() {
        assertEquals(new BigDecimal("0.00"),
                stockLoss(product(7, CategoriaBebida.BEBIDA_UNIDADE, "0", 600), TipoMovimentoEstoque.PERDA, -4));
        assertEquals(new BigDecimal("0.00"), volumeLoss(
                bottleOf(product(4, CategoriaBebida.BEBIDA_UNIDADE, "0.00", 1000)), TipoMovimentoVolume.PERDA, -40));
    }

    // ---- outros tipos ficam nulos ----

    @Test
    void otherMovementTypesKeepCostNull() {
        Produto beer = product(7, CategoriaBebida.BEBIDA_UNIDADE, "7.35", 600);
        assertNull(ledger.registrarEstoque(beer, TipoMovimentoEstoque.AJUSTE, -2, 10, null, 1, "Contagem").getCustoTotal());
        assertNull(ledger.registrarEstoque(beer, TipoMovimentoEstoque.ENTRADA, 5, 10, null, 1, "NF").getCustoTotal());
        ledger.registrarEstoque(beer, TipoMovimentoEstoque.VENDA, -2, 10, 77, 1);
        ledger.registrarEstoque(beer, TipoMovimentoEstoque.ABERTURA_GARRAFA, -1, 10, 77, 1);
        ledger.registrarEstoque(beer, TipoMovimentoEstoque.CANCELAMENTO, 2, 8, 77, 1);
        ledger.registrarEstoque(beer, TipoMovimentoEstoque.DEVOLUCAO, 1, 8, 77, 1);

        UnidadeBebida vodka = bottleOf(product(4, CategoriaBebida.BEBIDA_UNIDADE, "100.00", 1000));
        ledger.registrarVolume(vodka, TipoMovimentoVolume.VENDA, -50, 1000, 4, 77, 1);
        ledger.registrarVolume(vodka, TipoMovimentoVolume.ABERTURA, 0, 1000, null, 77, 1);
        ledger.registrarVolume(vodka, TipoMovimentoVolume.CANCELAMENTO, 50, 950, 4, 77, 1);
        assertNull(ledger.registrarVolume(vodka, TipoMovimentoVolume.AJUSTE, -10, 1000, null, null, 1, "Contagem")
                .getCustoTotal());

        assertEquals(6, stockRows.size());
        assertEquals(4, volumeRows.size());
        stockRows.forEach(m -> assertNull(m.getCustoTotal(), m.getTipo().name()));
        volumeRows.forEach(m -> assertNull(m.getCustoTotal(), m.getTipo().name()));
    }

    // ---- perda de drink: valor por ingrediente ----

    @Test
    void drinkLossWritesTheValueOfEachIngredientAndTheSumMatchesTheComposition() {
        ProdutoRepository products = mock(ProdutoRepository.class);
        ComboRepository combos = mock(ComboRepository.class);
        UnidadeBebidaRepository bottles = mock(UnidadeBebidaRepository.class);
        FuncionarioRepository employees = mock(FuncionarioRepository.class);
        BaixaDeDrinkService drinkLoss = new BaixaDeDrinkService(products, combos, bottles, employees, ledger,
                mock(EstoqueNotifier.class), mock(EntityManager.class));
        Funcionario operator = new Funcionario();
        operator.setIdFuncionario(1);
        operator.setNomeUsuario("João Victor");
        when(employees.findByEmail("operador@adega.com")).thenReturn(Optional.of(operator));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "operador@adega.com", null, List.of(new SimpleGrantedAuthority(PermissaoCodigo.ESTOQUE_PERDAS))));

        Produto vodka = product(4, CategoriaBebida.BEBIDA_UNIDADE, "100.00", 1000);
        vodka.setQtdUnidade(5);
        Produto energy = product(6, CategoriaBebida.BEBIDA_UNIDADE, "12.00", 2000);
        energy.setQtdUnidade(3);
        Produto ice = product(9, CategoriaBebida.DIVERSOS, "1.25", 0);
        ice.setQtdUnidade(10);
        Produto copao = product(11, CategoriaBebida.DRINK, null, null);
        copao.setNome("Copão");
        when(products.findById(11)).thenReturn(Optional.of(copao));
        List<Combo> composition = List.of(line(copao, vodka, 1, 40), line(copao, energy, 1, 100), line(copao, ice, 1, null));
        when(combos.findByProdutoPai(copao)).thenReturn(composition);
        UnidadeBebida vodkaBottle = openBottle(vodka, 50, 500);
        UnidadeBebida energyBottle = openBottle(energy, 60, 1000);
        when(bottles.findByProduto_IdProdutoInAndStatusInOrderByIdUnidadeBebidaAsc(anyCollection(), anyCollection()))
                .thenReturn(List.of(vodkaBottle, energyBottle));
        when(bottles.findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(4, StatusBebida.ABERTO))
                .thenReturn(Optional.of(vodkaBottle));
        when(bottles.findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(6, StatusBebida.ABERTO))
                .thenReturn(Optional.of(energyBottle));
        when(bottles.save(any(UnidadeBebida.class))).thenAnswer(i -> i.getArgument(0));

        drinkLoss.registrar(11, new BaixaDrinkRequestDTO(TipoSaidaVolume.PERDA, 2, "Copo caiu"));

        // Vodka 100,00 × 80 ÷ 1000 = 8,00; energético 12,00 × 200 ÷ 2000 = 1,20; gelo 1,25 × 2 = 2,50.
        assertEquals(2, volumeRows.size());
        assertEquals(new BigDecimal("8.00"), volumeRows.get(0).getCustoTotal());
        assertEquals(new BigDecimal("1.20"), volumeRows.get(1).getCustoTotal());
        assertEquals(1, stockRows.size());
        assertEquals(new BigDecimal("2.50"), stockRows.get(0).getCustoTotal());
        BigDecimal sum = volumeRows.get(0).getCustoTotal().add(volumeRows.get(1).getCustoTotal())
                .add(stockRows.get(0).getCustoTotal());
        // Custo da composição de 1 Copão (o mesmo da venda) × 2 drinks = 5,85 × 2 = 11,70.
        BigDecimal perDrink = CustoItemVenda.custoUnitario(copao, composition);
        assertEquals(new BigDecimal("5.85"), perDrink);
        assertEquals(perDrink.multiply(BigDecimal.valueOf(2)), sum);
    }

    private static Combo line(Produto drink, Produto component, int quantity, Integer ml) {
        Combo c = new Combo();
        c.setProdutoPai(drink);
        c.setProdutoFilho(component);
        c.setQuantidade(quantity);
        c.setQuantidadeMl(ml);
        return c;
    }

    private static UnidadeBebida openBottle(Produto product, int id, int ml) {
        UnidadeBebida u = new UnidadeBebida();
        u.setIdUnidadeBebida(id);
        u.setProduto(product);
        u.setStatus(StatusBebida.ABERTO);
        u.setMlInicial(product.getVolumeMl());
        u.setMlAtual(ml);
        return u;
    }
}
