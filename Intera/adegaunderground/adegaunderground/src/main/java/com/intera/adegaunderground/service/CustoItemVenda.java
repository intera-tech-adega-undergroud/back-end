package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Combo;
import com.intera.adegaunderground.entity.Produto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Custo unitário gravado no item da venda (item_evento.custo_unitario, migration 020): fotografia do custo no
 * momento da venda, nunca recalculada depois a partir do produto. {@code null} = sem custo confiável.
 * <ul>
 *   <li>Unidade (BEBIDA_UNIDADE, DIVERSOS): o {@code custoUnitario} atual do produto (null se não informado).</li>
 *   <li>Dose (BEBIDA_FRACIONADA) e DRINK: sempre null (o custo do produto é de garrafa; não se inventa custo de
 *       dose).</li>
 *   <li>Combo: soma de custo do componente × quantidade por combo, só se TODOS os componentes tiverem custo por
 *       esta mesma regra (componente dose ⇒ combo null); senão null.</li>
 * </ul>
 */
final class CustoItemVenda {

    private CustoItemVenda() {
    }

    /** Custo de 1 unidade do produto vendido; {@code composicao} só é lida para COMBO. */
    static BigDecimal custoUnitario(Produto produto, List<Combo> composicao) {
        CategoriaBebida categoria = produto.getCategoria() == null ? null : produto.getCategoria().getCategoria();
        if (categoria != CategoriaBebida.COMBO) {
            return custoSimples(produto);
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
        return soma.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal custoSimples(Produto produto) {
        CategoriaBebida categoria = produto.getCategoria() == null ? null : produto.getCategoria().getCategoria();
        if (categoria == null || categoria == CategoriaBebida.BEBIDA_FRACIONADA || categoria == CategoriaBebida.DRINK
                || categoria == CategoriaBebida.COMBO || produto.getCustoUnitario() == null) {
            return null;
        }
        return produto.getCustoUnitario().setScale(2, RoundingMode.HALF_UP);
    }
}
