package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.util.List;

/** GET /combos/{id} e resposta do PUT /combos/{id}/componentes: o combo e a composição, sem as entidades inteiras. */
public record ComboDTO(
        Integer idCombo,
        String nome,
        BigDecimal preco,
        Boolean ativo,
        List<ComponenteComboDTO> componentes
) {

    /** {@code ativo} nulo conta como ativo (coluna com DEFAULT 1 que aceita NULL). */
    public record ComponenteComboDTO(
            Integer idProduto,
            String nome,
            String categoria,
            Boolean ativo,
            Integer quantidade
    ) {
    }
}
