package com.intera.adegaunderground.entity;

/**
 * Movimentos de estoque (unidades) lançados à mão em POST /produtos/{id}/movimentos. Subconjunto de
 * TipoMovimentoEstoque, com a permissão que cada um exige.
 */
public enum TipoMovimentoManual {
    PERDA(TipoMovimentoEstoque.PERDA, PermissaoCodigo.ESTOQUE_PERDAS),
    AMOSTRA(TipoMovimentoEstoque.AMOSTRA, PermissaoCodigo.ESTOQUE_PERDAS),
    AJUSTE(TipoMovimentoEstoque.AJUSTE, PermissaoCodigo.ESTOQUE_AJUSTE);

    private final TipoMovimentoEstoque movimento;
    private final String permissao;

    TipoMovimentoManual(TipoMovimentoEstoque movimento, String permissao) {
        this.movimento = movimento;
        this.permissao = permissao;
    }

    public TipoMovimentoEstoque movimento() {
        return movimento;
    }

    public String permissao() {
        return permissao;
    }

    /** PERDA e AMOSTRA são saídas (quantidade positiva vira delta negativo); AJUSTE leva o sinal do corpo. */
    public boolean saida() {
        return this != AJUSTE;
    }
}
