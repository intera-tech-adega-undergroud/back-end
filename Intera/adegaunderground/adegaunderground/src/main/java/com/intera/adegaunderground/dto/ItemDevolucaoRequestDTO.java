package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

public record ItemDevolucaoRequestDTO(
        @NotNull @Positive Integer idProduto,
        @NotNull @Positive Integer quantidade,
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal valor,
        @NotNull Boolean retornaEstoque
) {
}
