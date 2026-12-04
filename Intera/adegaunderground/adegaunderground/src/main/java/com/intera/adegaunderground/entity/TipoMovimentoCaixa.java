package com.intera.adegaunderground.entity;

public enum TipoMovimentoCaixa {
    ENTRADA_ADICIONAL,
    SANGRIA,
    /** Sempre ligada a uma venda (id_evento obrigatório). */
    DEVOLUCAO_DINHEIRO
}
