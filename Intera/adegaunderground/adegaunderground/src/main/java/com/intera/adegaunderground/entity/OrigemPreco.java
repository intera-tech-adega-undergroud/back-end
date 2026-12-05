package com.intera.adegaunderground.entity;

/** Origem de uma linha do histórico de preços (coluna historico_preco_produto.origem, migration 007). */
public enum OrigemPreco {
    /** Preço com que o produto foi cadastrado (ou a foto inicial da migração); sem usuário. */
    INICIAL,
    /** Alteração feita pela aplicação, com o usuário que alterou. */
    APLICACAO,
    /** Alteração feita direto no banco, sem usuário. */
    BANCO
}
