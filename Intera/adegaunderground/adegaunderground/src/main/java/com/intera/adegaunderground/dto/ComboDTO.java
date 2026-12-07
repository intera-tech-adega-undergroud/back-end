package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * GET /combos/{id} e resposta do PUT /combos/{id}/componentes: o COMBO ou DRINK e a composição, sem as entidades
 * inteiras. {@code idCombo} é o id do dono da composição (nome mantido por compatibilidade).
 */
public record ComboDTO(
        Integer idCombo,
        String nome,
        BigDecimal preco,
        Boolean ativo,
        List<ComponenteComboDTO> componentes
) {

    /**
     * {@code ativo} nulo conta como ativo (coluna com DEFAULT 1 que aceita NULL). {@code quantidadeMl}: ml da
     * garrafa na linha em ml (só DRINK; aí {@code quantidade} = 1); null na linha em unidades.
     */
    public record ComponenteComboDTO(
            Integer idProduto,
            String nome,
            String categoria,
            Boolean ativo,
            Integer quantidade,
            Integer quantidadeMl
    ) {
    }
}
