package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Corpo de POST/PUT /promocoes. {@code alvo}: PRODUTO (com {@code idProduto}, sem {@code idCategoria}) ou
 * CATEGORIA (o contrário). {@code tipoBeneficio}: PERCENTUAL (0 < valor ≤ 100) ou VALOR (R$ por unidade, > 0).
 * Vigência semiaberta {@code [inicioVigencia, fimVigencia)}, no horário do servidor.
 */
public record PromocaoRequestDTO(
        @NotBlank @Size(max = 100) String nome,
        @NotBlank String alvo,
        @Positive Integer idProduto,
        @Positive Integer idCategoria,
        @NotBlank String tipoBeneficio,
        @NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal valor,
        @NotNull LocalDateTime inicioVigencia,
        @NotNull LocalDateTime fimVigencia
) {
}
