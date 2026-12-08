package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.TipoSaidaVolume;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Corpo de POST /unidadesBebidas/{id}/saidas. O usuário e o horário vêm do servidor. */
public record SaidaVolumeRequestDTO(
        @NotNull TipoSaidaVolume tipo,
        @NotNull @Positive Integer ml,
        @NotBlank @Size(max = 255) String motivo
) {
}
