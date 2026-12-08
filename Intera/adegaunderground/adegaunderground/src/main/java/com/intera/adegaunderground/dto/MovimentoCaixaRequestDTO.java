package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Corpo da sangria e da entrada adicional. Usuário e horário vêm do servidor (token e relógio). */
public record MovimentoCaixaRequestDTO(
        @NotNull(message = "Informe o valor") @Positive @Digits(integer = 8, fraction = 2) BigDecimal valor,
        @NotBlank(message = "Informe o motivo") @Size(max = 255) String motivo
) {
}
