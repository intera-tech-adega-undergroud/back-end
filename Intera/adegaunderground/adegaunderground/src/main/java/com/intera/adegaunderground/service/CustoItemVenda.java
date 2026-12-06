package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Combo;
import com.intera.adegaunderground.entity.Produto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Custo unitário gravado no item da venda (item_evento.custo_unitario, migration 020): fotografia do custo no
 * momento da venda, nunca recalculada depois a partir do produto (vendas antigas ficam como foram gravadas).
 * {@code null} = sem custo confiável.
 * <ul>
 *   <li>Unidade (BEBIDA_UNIDADE, DIVERSOS): o {@code custoUnitario} atual do produto (null se não informado).</li>
 *   <li>Dose (BEBIDA_FRACIONADA): o {@code custoUnitario} da própria dose, se informado (custo manual, vale
 *       até 0,00). Senão, derivado da garrafa de origem ({@code produtoPai}):
 *       custo da garrafa × volume da dose ÷ volume da garrafa, se a garrafa tiver custo e os dois volumes forem
 *       maiores que zero. Senão null.</li>
 *   <li>DRINK: só o custo manual ({@code custoUnitario} do drink); senão null.</li>
 *   <li>Combo: soma de custo do componente × quantidade por combo, com esta mesma regra para cada componente
 *       (componente dose usa o custo manual ou o derivado da garrafa); se algum componente ficar sem custo, o
 *       combo fica null.</li>
 * </ul>
 * O cálculo usa escala interna de {@value #ESCALA_INTERNA} casas e arredonda HALF_UP para 2 casas só no
 * resultado final (inclusive no combo, depois de somar os componentes).
 * <p>
 * {@code produtoPai} é {@code @ManyToOne} sem {@code fetch} (EAGER) e a classe só é chamada dentro da transação
 * de {@code EventoService.salvarVenda}; o pai é lido pelos getters, então funciona também se vier como proxy.
 */
final class CustoItemVenda {

    private static final int ESCALA_INTERNA = 10;

    private CustoItemVenda() {
    }

    /** Custo de 1 unidade do produto vendido; {@code composicao} só é lida para COMBO. */
    static BigDecimal custoUnitario(Produto produto, List<Combo> composicao) {
        CategoriaBebida categoria = categoria(produto);
        if (categoria != CategoriaBebida.COMBO) {
            return arredondar(custoSimples(produto));
        }
        if (composicao == null || composicao.isEmpty()) {
            return null;
        }
        BigDecimal soma = BigDecimal.ZERO;
        for (Combo componente : composicao) {
            BigDecimal custo = componente.getProdutoFilho() == null ? null : custoSimples(componente.getProdutoFilho());
            if (custo == null || componente.getQuantidade() == null) {
                return null;
            }
            soma = soma.add(custo.multiply(BigDecimal.valueOf(componente.getQuantidade())));
        }
        return arredondar(soma);
    }

    /** Custo sem arredondar (escala interna); null = sem custo confiável. COMBO aninhado não tem custo. */
    private static BigDecimal custoSimples(Produto produto) {
        CategoriaBebida categoria = categoria(produto);
        if (categoria == null || categoria == CategoriaBebida.COMBO) {
            return null;
        }
        if (produto.getCustoUnitario() != null) {
            // Unidade, diversos, drink e dose com custo manual.
            return produto.getCustoUnitario();
        }
        if (categoria == CategoriaBebida.BEBIDA_FRACIONADA) {
            return custoDerivadoDaGarrafa(produto);
        }
        return null;
    }

    /** custo da garrafa × volume da dose ÷ volume da garrafa; null se faltar custo ou volume (> 0). */
    private static BigDecimal custoDerivadoDaGarrafa(Produto dose) {
        Produto garrafa = dose.getProdutoPai();
        if (garrafa == null || garrafa.getCustoUnitario() == null) {
            return null;
        }
        Integer volumeDose = dose.getVolumeMl();
        Integer volumeGarrafa = garrafa.getVolumeMl();
        if (volumeDose == null || volumeDose <= 0 || volumeGarrafa == null || volumeGarrafa <= 0) {
            return null;
        }
        return garrafa.getCustoUnitario()
                .multiply(BigDecimal.valueOf(volumeDose))
                .divide(BigDecimal.valueOf(volumeGarrafa), ESCALA_INTERNA, RoundingMode.HALF_UP);
    }

    private static CategoriaBebida categoria(Produto produto) {
        return produto.getCategoria() == null ? null : produto.getCategoria().getCategoria();
    }

    private static BigDecimal arredondar(BigDecimal valor) {
        return valor == null ? null : valor.setScale(2, RoundingMode.HALF_UP);
    }
}
