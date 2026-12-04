package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

public record AbrirCaixaDTO(
        @NotNull(message = "Informe o fundo inicial (troco)") @PositiveOrZero BigDecimal fundoInicial
) {
}
