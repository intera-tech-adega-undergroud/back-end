package com.intera.adegaunderground.dto;

import java.time.LocalDate;
import java.util.List;

/** Ranking por vendedor no período (escopo sempre LOJA), com a ordem e o limite aplicados. */
public record RankingVendedoresDashboardDTO(
        EscopoDashboardDTO escopo,
        LocalDate dataInicio,
        LocalDate dataFim,
        String ordem,
        int limite,
        List<VendedorRankingDTO> vendedores
) {
    public static final String FATURAMENTO = "FATURAMENTO";
    public static final String QUANTIDADE = "QUANTIDADE";
}
