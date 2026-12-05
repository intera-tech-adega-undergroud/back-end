package com.intera.adegaunderground.dto;

import java.time.LocalDate;
import java.util.List;

/** Produtos mais vendidos no período e escopo aplicados (os mesmos do resumo), com o limite aplicado. */
public record MaisVendidosDashboardDTO(
        EscopoDashboardDTO escopo,
        LocalDate dataInicio,
        LocalDate dataFim,
        int limite,
        List<ProdutoMaisVendidoDTO> produtos
) {
}
