package com.intera.adegaunderground.service;

import com.intera.adegaunderground.service.LucroBrutoEstimado.Movimento;
import com.intera.adegaunderground.service.LucroBrutoEstimado.Resultado;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Cobertura de custo e lucro bruto estimado do dashboard (regra pura). */
class LucroBrutoEstimadoTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static Movimento mov(String valor, String comCusto, String custo, long semCusto, long linhas) {
        return new Movimento(d(valor), d(comCusto), d(custo), semCusto, linhas);
    }

    @Test
    void fullCoverageFillsTheGrossProfit() {
        // Vendas: R$ 100 de receita (já com desconto), custo 2 × 20 + 1 × 15 = 55.
        Resultado r = LucroBrutoEstimado.calcular(d("100.00"), mov("100.00", "100.00", "55.00", 0, 2), Movimento.VAZIO);
        assertEquals(d("100.00"), r.coberturaCusto());
        assertEquals(d("45.00"), r.lucroBrutoEstimado());
    }

    @Test
    void coverageBelowOneHundredLeavesTheProfitNull() {
        // R$ 75 de R$ 100 com custo: 75%.
        Resultado r = LucroBrutoEstimado.calcular(d("100.00"), mov("100.00", "75.00", "40.00", 1, 2), Movimento.VAZIO);
        assertEquals(d("75.00"), r.coberturaCusto());
        assertNull(r.lucroBrutoEstimado());
    }

    @Test
    void coverageIsRoundedDownSoItNeverShowsOneHundredWithoutProfit() {
        Resultado r = LucroBrutoEstimado.calcular(d("1000.00"), mov("1000.00", "999.96", "500.00", 1, 3), Movimento.VAZIO);
        assertEquals(d("99.99"), r.coberturaCusto());
        assertNull(r.lucroBrutoEstimado());
    }

    @Test
    void itemWithoutCostAndZeroRevenueStillBlocksTheProfit() {
        // Item sem custo dado de graça (receita 0): a receita coberta é 100%, mas o custo dele é desconhecido.
        Resultado r = LucroBrutoEstimado.calcular(d("50.00"), mov("50.00", "50.00", "20.00", 1, 2), Movimento.VAZIO);
        assertEquals(d("99.99"), r.coberturaCusto());
        assertNull(r.lucroBrutoEstimado());
    }

    @Test
    void returnWithTheOriginalSnapshotGivesTheCostBack() {
        // Vendido: R$ 100, custo 60. Devolvido: R$ 30 de um item cujo custo gravado na venda é 18.
        // Líquido 70; custo líquido 60 − 18 = 42; lucro 28.
        Resultado r = LucroBrutoEstimado.calcular(d("70.00"), mov("100.00", "100.00", "60.00", 0, 2),
                mov("30.00", "30.00", "18.00", 0, 1));
        assertEquals(d("100.00"), r.coberturaCusto());
        assertEquals(d("28.00"), r.lucroBrutoEstimado());
    }

    @Test
    void returnOfAnItemWithoutSnapshotLowersTheCoverage() {
        // Devolução de venda antiga (sem custo gravado): R$ 30 de R$ 130 sem custo → 76,92%.
        Resultado r = LucroBrutoEstimado.calcular(d("70.00"), mov("100.00", "100.00", "60.00", 0, 2),
                mov("30.00", "0", "0", 1, 1));
        assertEquals(d("76.92"), r.coberturaCusto());
        assertNull(r.lucroBrutoEstimado());
    }

    @Test
    void periodWithoutMovementHasNoCoverageNorProfit() {
        Resultado r = LucroBrutoEstimado.calcular(BigDecimal.ZERO, Movimento.VAZIO, Movimento.VAZIO);
        assertNull(r.coberturaCusto());
        assertNull(r.lucroBrutoEstimado());
    }
}
