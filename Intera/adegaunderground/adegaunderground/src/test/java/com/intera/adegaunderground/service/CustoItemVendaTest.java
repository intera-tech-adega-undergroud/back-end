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

/** Fotografia do custo no item da venda (020): unidade, sem custo, dose/drink e combo completo ou parcial. */
class CustoItemVendaTest {

    private static Produto produto(CategoriaBebida tipo, String custo) {
        Categoria categoria = new Categoria();
        categoria.setCategoria(tipo);
        Produto p = new Produto();
        p.setCategoria(categoria);
        p.setCustoUnitario(custo == null ? null : new BigDecimal(custo));
        return p;
    }

    private static Combo componente(Produto filho, int quantidade) {
        Combo c = new Combo();
        c.setProdutoFilho(filho);
        c.setQuantidade(quantidade);
        return c;
    }

    @Test
    void unitProductCopiesTheCurrentCost() {
        assertEquals(new BigDecimal("7.35"), CustoItemVenda.custoUnitario(produto(CategoriaBebida.BEBIDA_UNIDADE, "7.35"), List.of()));
        assertEquals(new BigDecimal("2.50"), CustoItemVenda.custoUnitario(produto(CategoriaBebida.DIVERSOS, "2.5"), List.of()));
    }

    @Test
    void productWithoutCostGivesNull() {
        assertNull(CustoItemVenda.custoUnitario(produto(CategoriaBebida.BEBIDA_UNIDADE, null), List.of()));
    }

    @Test
    void doseAndDrinkNeverGetACostEvenIfTheProductHasOne() {
        assertNull(CustoItemVenda.custoUnitario(produto(CategoriaBebida.BEBIDA_FRACIONADA, "90.00"), List.of()));
        assertNull(CustoItemVenda.custoUnitario(produto(CategoriaBebida.DRINK, "5.00"), List.of()));
    }

    @Test
    void comboSumsComponentCostsTimesQuantityWhenAllHaveCost() {
        Produto combo = produto(CategoriaBebida.COMBO, "999.00");   // custo do próprio combo é ignorado
        List<Combo> composicao = List.of(
                componente(produto(CategoriaBebida.BEBIDA_UNIDADE, "40.00"), 1),
                componente(produto(CategoriaBebida.DIVERSOS, "1.25"), 4));
        assertEquals(new BigDecimal("45.00"), CustoItemVenda.custoUnitario(combo, composicao));
    }

    @Test
    void comboWithAComponentWithoutCostOrADoseGivesNull() {
        Produto combo = produto(CategoriaBebida.COMBO, null);
        assertNull(CustoItemVenda.custoUnitario(combo, List.of(
                componente(produto(CategoriaBebida.BEBIDA_UNIDADE, "40.00"), 1),
                componente(produto(CategoriaBebida.DIVERSOS, null), 4))));
        assertNull(CustoItemVenda.custoUnitario(combo, List.of(
                componente(produto(CategoriaBebida.BEBIDA_UNIDADE, "40.00"), 1),
                componente(produto(CategoriaBebida.BEBIDA_FRACIONADA, "90.00"), 2))));
        assertNull(CustoItemVenda.custoUnitario(combo, List.of()));
    }
}
