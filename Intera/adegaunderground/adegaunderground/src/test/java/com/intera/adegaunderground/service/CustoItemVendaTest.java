package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.Categoria;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Combo;
import com.intera.adegaunderground.entity.Produto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Fotografia do custo no item da venda (020): unidade, sem custo, dose (manual ou derivada da garrafa), drink
 * (manual ou soma da composição em ml e unidades) e combo completo ou parcial.
 */
class CustoItemVendaTest {

    private static Produto produto(CategoriaBebida tipo, String custo) {
        Categoria categoria = new Categoria();
        categoria.setCategoria(tipo);
        Produto p = new Produto();
        p.setCategoria(categoria);
        p.setCustoUnitario(custo == null ? null : new BigDecimal(custo));
        return p;
    }

    private static Produto garrafa(String custo, Integer volumeMl) {
        Produto p = produto(CategoriaBebida.BEBIDA_UNIDADE, custo);
        p.setVolumeMl(volumeMl);
        return p;
    }

    /** Dose sem custo manual (salvo {@code custo}), ligada à garrafa de origem. */
    private static Produto dose(String custo, Integer volumeMl, Produto garrafa) {
        Produto p = produto(CategoriaBebida.BEBIDA_FRACIONADA, custo);
        p.setVolumeMl(volumeMl);
        p.setProdutoPai(garrafa);
        return p;
    }

    private static Combo componente(Produto filho, int quantidade) {
        Combo c = new Combo();
        c.setProdutoFilho(filho);
        c.setQuantidade(quantidade);
        return c;
    }

    private static BigDecimal custo(Produto produto) {
        return CustoItemVenda.custoUnitario(produto, List.of());
    }

    // ---- Unidade ----

    @Test
    void unitProductCopiesTheCurrentCost() {
        assertEquals(new BigDecimal("7.35"), custo(produto(CategoriaBebida.BEBIDA_UNIDADE, "7.35")));
        assertEquals(new BigDecimal("2.50"), custo(produto(CategoriaBebida.DIVERSOS, "2.5")));
    }

    @Test
    void productWithoutCostGivesNull() {
        assertNull(custo(produto(CategoriaBebida.BEBIDA_UNIDADE, null)));
    }

    // ---- Dose ----

    @Test
    void doseWithManualCostUsesItEvenWhenZeroAndIgnoresTheBottle() {
        Produto garrafa = garrafa("100.00", 1000);
        assertEquals(new BigDecimal("3.20"), custo(dose("3.2", 50, garrafa)));
        assertEquals(new BigDecimal("0.00"), custo(dose("0.00", 50, garrafa)));
        assertEquals(new BigDecimal("0.00"), custo(dose("0", 50, null)));
    }

    @Test
    void doseWithoutManualCostIsDerivedFromTheBottle() {
        assertEquals(new BigDecimal("5.00"), custo(dose(null, 50, garrafa("100.00", 1000))));
        // 89,90 × 50 ÷ 750 = 5,99333… → 5,99
        assertEquals(new BigDecimal("5.99"), custo(dose(null, 50, garrafa("89.90", 750))));
    }

    @Test
    void derivedDoseCostRoundsHalfUpOnlyAtTheEnd() {
        // 10,01 × 50 ÷ 1000 = 0,5005 → 0,50
        assertEquals(new BigDecimal("0.50"), custo(dose(null, 50, garrafa("10.01", 1000))));
        // 10,10 × 50 ÷ 1000 = 0,505 → HALF_UP → 0,51
        assertEquals(new BigDecimal("0.51"), custo(dose(null, 50, garrafa("10.10", 1000))));
    }

    @Test
    void doseWithoutBottleOrWithBottleWithoutCostGivesNull() {
        assertNull(custo(dose(null, 50, null)));
        assertNull(custo(dose(null, 50, garrafa(null, 1000))));
    }

    @Test
    void doseWithZeroOrMissingVolumeOnTheBottleOrTheDoseGivesNull() {
        assertNull(custo(dose(null, 50, garrafa("100.00", 0))));
        assertNull(custo(dose(null, 50, garrafa("100.00", null))));
        assertNull(custo(dose(null, 0, garrafa("100.00", 1000))));
        assertNull(custo(dose(null, null, garrafa("100.00", 1000))));
    }

    // ---- Drink ----

    private static Combo ml(Produto garrafa, int quantidadeMl) {
        Combo c = componente(garrafa, 1);
        c.setQuantidadeMl(quantidadeMl);
        return c;
    }

    private static BigDecimal custoDrink(String custoManual, Combo... composicao) {
        return CustoItemVenda.custoUnitario(produto(CategoriaBebida.DRINK, custoManual), List.of(composicao));
    }

    @Test
    void drinkWithManualCostUsesItAndIgnoresTheComposition() {
        assertEquals(new BigDecimal("5.00"), custoDrink("5.00"));
        assertEquals(new BigDecimal("0.00"), custoDrink("0.00", ml(garrafa("100.00", 1000), 50)));
        assertEquals(new BigDecimal("7.50"), custoDrink("7.5", ml(garrafa(null, 1000), 50)));
    }

    @Test
    void drinkWithoutManualCostSumsMlAndUnitLines() {
        // Vodka 100,00/1000 ml × 50 ml = 5,00; Monster 6,50 × 1; gelo 1,25 × 2; dose derivada 89,90/750 × 50 = 5,99333…
        // 5,00 + 6,50 + 2,50 + 5,99333… = 19,99333… → 19,99
        assertEquals(new BigDecimal("19.99"), custoDrink(null,
                ml(garrafa("100.00", 1000), 50),
                componente(produto(CategoriaBebida.BEBIDA_UNIDADE, "6.50"), 1),
                componente(produto(CategoriaBebida.DIVERSOS, "1.25"), 2),
                componente(dose(null, 50, garrafa("89.90", 750)), 1)));
    }

    @Test
    void drinkCostRoundsHalfUpOnlyAtTheEnd() {
        // 2 linhas de 89,90 × 50 ÷ 750 = 5,99333… cada: 11,98666… → 11,99 (arredondando cada linha seria 11,98).
        assertEquals(new BigDecimal("11.99"), custoDrink(null,
                ml(garrafa("89.90", 750), 50),
                ml(garrafa("89.90", 750), 50)));
        // 10,10 × 50 ÷ 1000 = 0,505 → 0,51
        assertEquals(new BigDecimal("0.51"), custoDrink(null, ml(garrafa("10.10", 1000), 50)));
    }

    @Test
    void drinkWithAnIngredientWithoutCostGivesNull() {
        // garrafa em ml sem custo
        assertNull(custoDrink(null,
                ml(garrafa(null, 1000), 50),
                componente(produto(CategoriaBebida.DIVERSOS, "1.25"), 2)));
        // garrafa em ml sem volume
        assertNull(custoDrink(null, ml(garrafa("100.00", 0), 50)));
        assertNull(custoDrink(null, ml(garrafa("100.00", null), 50)));
        // linha em unidades sem custo
        assertNull(custoDrink(null,
                ml(garrafa("100.00", 1000), 50),
                componente(produto(CategoriaBebida.DIVERSOS, null), 2)));
        // dose sem custo manual e garrafa de origem sem custo
        assertNull(custoDrink(null, componente(dose(null, 50, garrafa(null, 1000)), 1)));
    }

    @Test
    void drinkWithoutManualCostAndEmptyCompositionGivesNull() {
        assertNull(custoDrink(null));
        assertNull(CustoItemVenda.custoUnitario(produto(CategoriaBebida.DRINK, null), null));

        // O produtoPai antigo do seed não é usado para custo de drink.
        Produto drinkSemCusto = produto(CategoriaBebida.DRINK, null);
        drinkSemCusto.setVolumeMl(200);
        drinkSemCusto.setProdutoPai(garrafa("100.00", 1000));
        assertNull(custo(drinkSemCusto));
    }

    // ---- Combo ----

    @Test
    void comboSumsComponentCostsTimesQuantityWhenAllHaveCost() {
        Produto combo = produto(CategoriaBebida.COMBO, "999.00");   // custo do próprio combo é ignorado
        List<Combo> composicao = List.of(
                componente(produto(CategoriaBebida.BEBIDA_UNIDADE, "40.00"), 1),
                componente(produto(CategoriaBebida.DIVERSOS, "1.25"), 4));
        assertEquals(new BigDecimal("45.00"), CustoItemVenda.custoUnitario(combo, composicao));
    }

    @Test
    void comboWithADoseThatHasCostIncludesTheDose() {
        Produto combo = produto(CategoriaBebida.COMBO, null);
        // 40,00 + 2 × 5,00 (dose derivada) + 1 × 3,00 (dose manual) = 53,00
        assertEquals(new BigDecimal("53.00"), CustoItemVenda.custoUnitario(combo, List.of(
                componente(produto(CategoriaBebida.BEBIDA_UNIDADE, "40.00"), 1),
                componente(dose(null, 50, garrafa("100.00", 1000)), 2),
                componente(dose("3.00", 50, null), 1))));
        // Arredonda só no fim: 3 × 5,99333… = 17,98 (e não 3 × 5,99 = 17,97).
        assertEquals(new BigDecimal("17.98"), CustoItemVenda.custoUnitario(combo, List.of(
                componente(dose(null, 50, garrafa("89.90", 750)), 3))));
    }

    @Test
    void comboWithAComponentWithoutCostGivesNull() {
        Produto combo = produto(CategoriaBebida.COMBO, null);
        assertNull(CustoItemVenda.custoUnitario(combo, List.of(
                componente(produto(CategoriaBebida.BEBIDA_UNIDADE, "40.00"), 1),
                componente(produto(CategoriaBebida.DIVERSOS, null), 4))));
        // Dose sem custo manual e garrafa sem custo.
        assertNull(CustoItemVenda.custoUnitario(combo, List.of(
                componente(produto(CategoriaBebida.BEBIDA_UNIDADE, "40.00"), 1),
                componente(dose(null, 50, garrafa(null, 1000)), 2))));
        assertNull(CustoItemVenda.custoUnitario(combo, List.of()));
    }
}
