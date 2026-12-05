package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.TipoMovimentoManual;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Corpo de POST /produtos/{id}/movimentos. PERDA e AMOSTRA: quantidade > 0 (sai do estoque). AJUSTE: quantidade
 * com sinal (delta, diferente de zero). O responsável e o horário vêm do servidor.
 */
public record MovimentoEstoqueRequestDTO(
        @NotNull TipoMovimentoManual tipo,
        @NotNull Integer quantidade,
        @NotBlank @Size(max = 255) String motivo
) {
}
