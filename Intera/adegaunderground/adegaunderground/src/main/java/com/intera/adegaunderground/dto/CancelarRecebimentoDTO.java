package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Corpo de POST /fiados/recebimentos/{id}/cancelamento (D-W). */
public record CancelarRecebimentoDTO(
        @NotBlank @Size(max = 255) String motivo
) {
}
