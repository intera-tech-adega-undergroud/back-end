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
 *   <li>DRINK: o custo manual ({@code custoUnitario} do drink, ≥ 0) se informado. Senão, soma da composição
 *       (tbl_combo): linha em unidades = custo do componente pela regra simples (dose inclusa) × quantidade;
 *       linha em ml = custo da garrafa × quantidadeMl ÷ volumeMl da garrafa. Composição vazia ou qualquer linha
 *       sem custo ⇒ null. O EventoService passa a composição cadastrada do drink no momento da venda.</li>
 *   <li>Combo: soma de custo do componente × quantidade por combo, com esta mesma regra para cada componente
 *       (componente dose usa o custo manual ou o derivado da garrafa); se algum componente ficar sem custo, o
 *       combo fica null.</li>
 * </ul>
 * As mesmas regras dão o valor congelado das perdas e amostras nos livros de estoque e de volume
 * ({@link #custoDeUnidades} e {@link #custoDeMl}, usados pelo {@code MovimentacaoEstoqueService}).
 * <p>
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

    /** Custo de 1 unidade do produto vendido; {@code composicao} só é lida para COMBO e DRINK sem custo manual. */
    static BigDecimal custoUnitario(Produto produto, List<Combo> composicao) {
        CategoriaBebida categoria = categoria(produto);
        if (categoria == CategoriaBebida.DRINK) {
            return arredondar(produto.getCustoUnitario() != null
                    ? produto.getCustoUnitario()
                    : custoDaComposicaoDoDrink(composicao));
        }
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

    /**
     * Valor em R$ de {@code quantidade} unidades saídas do livro de estoque (perda/amostra, migration 023): custo
     * pela regra simples (unidade, diversos; dose manual ou derivada da garrafa) × quantidade, arredondado no fim.
     * Null sem custo confiável.
     */
    static BigDecimal custoDeUnidades(Produto produto, int quantidade) {
        BigDecimal custo = produto == null ? null : custoSimples(produto);
        return custo == null ? null : arredondar(custo.multiply(BigDecimal.valueOf(quantidade)));
    }

    /**
     * Valor em R$ de {@code ml} saídos de uma garrafa (perda/amostra, migration 023): custo da garrafa × ml ÷
     * volumeMl da garrafa, arredondado no fim. Null se a garrafa não tem custo ou volume (&gt; 0).
     */
    static BigDecimal custoDeMl(Produto garrafa, int ml) {
        return garrafa == null ? null : arredondar(custoProporcionalDaGarrafa(garrafa, ml));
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

    /** Soma das linhas da composição do drink, sem arredondar; null se vazia ou se alguma linha não tiver custo. */
    private static BigDecimal custoDaComposicaoDoDrink(List<Combo> composicao) {
        if (composicao == null || composicao.isEmpty()) {
            return null;
        }
        BigDecimal soma = BigDecimal.ZERO;
        for (Combo linha : composicao) {
            Produto componente = linha.getProdutoFilho();
            if (componente == null) {
                return null;
            }
            BigDecimal custo;
            if (linha.getQuantidadeMl() != null) {
                custo = custoProporcionalDaGarrafa(componente, linha.getQuantidadeMl());
            } else {
                BigDecimal unitario = custoSimples(componente);
                custo = unitario == null || linha.getQuantidade() == null
                        ? null
                        : unitario.multiply(BigDecimal.valueOf(linha.getQuantidade()));
            }
            if (custo == null) {
                return null;
            }
            soma = soma.add(custo);
        }
        return soma;
    }

    /** custo da garrafa × ml ÷ volumeMl da garrafa (escala interna); null se faltar custo ou volume (> 0). */
    private static BigDecimal custoProporcionalDaGarrafa(Produto garrafa, Integer ml) {
        if (garrafa.getCustoUnitario() == null || ml == null || ml <= 0
                || garrafa.getVolumeMl() == null || garrafa.getVolumeMl() <= 0) {
            return null;
        }
        return garrafa.getCustoUnitario()
                .multiply(BigDecimal.valueOf(ml))
                .divide(BigDecimal.valueOf(garrafa.getVolumeMl()), ESCALA_INTERNA, RoundingMode.HALF_UP);
    }

    /** custo da garrafa × volume da dose ÷ volume da garrafa; null se faltar custo ou volume (> 0). */
    private static BigDecimal custoDerivadoDaGarrafa(Produto dose) {
        Produto garrafa = dose.getProdutoPai();
        return garrafa == null ? null : custoProporcionalDaGarrafa(garrafa, dose.getVolumeMl());
    }

    private static CategoriaBebida categoria(Produto produto) {
        return produto.getCategoria() == null ? null : produto.getCategoria().getCategoria();
    }

    private static BigDecimal arredondar(BigDecimal valor) {
        return valor == null ? null : valor.setScale(2, RoundingMode.HALF_UP);
    }
}
