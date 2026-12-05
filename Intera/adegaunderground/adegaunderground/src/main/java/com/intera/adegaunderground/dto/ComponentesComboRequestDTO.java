package com.intera.adegaunderground.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Corpo de PUT /combos/{id}/componentes: a composição inteira (substitui a atual). */
public record ComponentesComboRequestDTO(
        @NotEmpty @Size(max = 50) List<@NotNull @Valid Item> componentes
) {
    public record Item(
            @NotNull Integer idProduto,
            @NotNull @Positive Integer quantidade
    ) {
    }
}
