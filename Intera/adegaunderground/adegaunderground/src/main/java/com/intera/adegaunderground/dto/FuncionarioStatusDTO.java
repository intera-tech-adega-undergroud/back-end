package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.NotNull;

public record FuncionarioStatusDTO(
        @NotNull(message = "Informe se o funcionário deve ficar ativo") Boolean ativo
) {
}
