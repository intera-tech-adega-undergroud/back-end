package com.intera.adegaunderground.dto;

/** Escopo aplicado ao dashboard: {@code tipo} LOJA (loja inteira, {@code idCaixa} nulo) ou CAIXA (um caixa). */
public record EscopoDashboardDTO(String tipo, Integer idCaixa) {
    public static final String LOJA = "LOJA";
    public static final String CAIXA = "CAIXA";
}
