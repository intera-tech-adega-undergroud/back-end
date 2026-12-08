package com.intera.adegaunderground.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Lucro bruto estimado e cobertura de custo do dashboard (regra pura, sem banco).
 * <p>
 * Cobertura = 100 × (receita dos itens vendidos com custo + valor devolvido de itens cujo item original tem custo)
 * ÷ (receita vendida + valor devolvido), arredondada PARA BAIXO com 2 casas (99,996 nunca vira 100). A receita do
 * item já tem o desconto da venda rateado. Item vendido ou devolvido sem custo e com valor 0 também tira a cobertura
 * de 100 (no máximo 99,99), porque o custo dele é desconhecido. Sem nenhum item vendido nem devolvido: cobertura e
 * lucro null.
 * <p>
 * Lucro = faturamento líquido − (custo vendido − custo devolvido), só quando a cobertura é 100; senão null. O custo
 * devolvido usa o custo gravado no item ORIGINAL da venda (snapshot), nunca o custo atual do produto.
 */
public final class LucroBrutoEstimado {

    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final BigDecimal QUASE_CEM = new BigDecimal("99.99");

    /** Agregado de itens (vendidos ou devolvidos) no período. */
    public record Movimento(BigDecimal valor, BigDecimal valorComCusto, BigDecimal custo, long itensSemCusto,
                            long linhas) {
        public static final Movimento VAZIO = new Movimento(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, 0);
    }

    public record Resultado(BigDecimal coberturaCusto, BigDecimal lucroBrutoEstimado) {
    }

    private LucroBrutoEstimado() {
    }

    public static Resultado calcular(BigDecimal faturamentoLiquido, Movimento vendido, Movimento devolvido) {
        if (vendido.linhas() + devolvido.linhas() == 0) {
            return new Resultado(null, null);
        }
        boolean algumSemCusto = vendido.itensSemCusto() + devolvido.itensSemCusto() > 0;
        BigDecimal total = vendido.valor().add(devolvido.valor());
        BigDecimal coberto = vendido.valorComCusto().add(devolvido.valorComCusto());
        BigDecimal cobertura;
        if (total.signum() <= 0) {
            cobertura = algumSemCusto ? BigDecimal.ZERO.setScale(2) : CEM.setScale(2);
        } else {
            cobertura = coberto.multiply(CEM).divide(total, 2, RoundingMode.DOWN).min(CEM.setScale(2));
            if (algumSemCusto && cobertura.compareTo(CEM) >= 0) {
                cobertura = QUASE_CEM;
            }
        }
        if (algumSemCusto || cobertura.compareTo(CEM) != 0) {
            return new Resultado(cobertura, null);
        }
        BigDecimal custoLiquido = vendido.custo().subtract(devolvido.custo());
        return new Resultado(cobertura,
                faturamentoLiquido.subtract(custoLiquido).setScale(2, RoundingMode.HALF_UP));
    }
}
