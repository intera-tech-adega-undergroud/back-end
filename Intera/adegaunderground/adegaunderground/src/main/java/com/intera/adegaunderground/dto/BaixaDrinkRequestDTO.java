package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.TipoSaidaVolume;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Corpo de POST /drinks/{id}/baixas: perda ou amostra de {@code quantidade} drinks prontos. O responsável e o
 * horário vêm do servidor.
 */
public record BaixaDrinkRequestDTO(
        @NotNull TipoSaidaVolume tipo,
        @NotNull @Positive Integer quantidade,
        @NotBlank @Size(max = 255) String motivo
) {
}
