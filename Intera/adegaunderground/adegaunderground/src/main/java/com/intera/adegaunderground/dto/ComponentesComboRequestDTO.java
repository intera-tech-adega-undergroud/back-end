package com.intera.adegaunderground.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Corpo de PUT /combos/{id}/componentes: a composição inteira do COMBO ou DRINK (substitui a atual). */
public record ComponentesComboRequestDTO(
        @NotEmpty @Size(max = 50) List<@NotNull @Valid Item> componentes
) {
    /**
     * {@code quantidade}: unidades do componente. {@code quantidadeMl} (opcional, só em DRINK): ml da garrafa;
     * quando informado, a linha é em ml e {@code quantidade} é ignorada (gravada como 1). As regras de ml
     * (categoria, volume, valor > 0) são validadas no ComboService.
     */
    public record Item(
            @NotNull Integer idProduto,
            Integer quantidade,
            Integer quantidadeMl
    ) {
        @com.fasterxml.jackson.annotation.JsonIgnore
        @AssertTrue(message = "informe quantidade maior que zero (ou quantidadeMl, só na composição de DRINK)")
        public boolean isQuantidadeInformada() {
            return quantidadeMl != null || (quantidade != null && quantidade > 0);
        }
    }
}
