package com.intera.adegaunderground.dto;

/** Produto que precisa de reposição, com a gravidade do alerta de estoque (CRITICAL, HIGH, MEDIUM). */
public record ReposicaoProdutoDTO(
        Integer idProduto,
        String nome,
        String categoria,
        Integer saldo,
        Integer minimo,
        String gravidade,
        String mensagem
) {
}
