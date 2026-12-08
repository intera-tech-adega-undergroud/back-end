package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record FecharCaixaDTO(
        @NotNull(message = "Informe o valor contado em dinheiro") @PositiveOrZero BigDecimal valorContado,
        @Size(max = 255) String observacao
) {
}
