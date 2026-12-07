package com.intera.adegaunderground.cache;

/**
 * Evento interno: uma operação mudou números do dashboard (venda, cancelamento, devolução, fiado, caixa).
 * {@code origem} só serve para log. Tratado após o commit por {@link DashboardCacheInvalidationListener}.
 */
public record DashboardDadosAlteradosEvent(String origem) {

    public static final String VENDA_REGISTRADA = "venda_registrada";
    public static final String VENDA_CANCELADA = "venda_cancelada";
    public static final String DEVOLUCAO_PARCIAL = "devolucao_parcial";
    public static final String RECEBIMENTO_FIADO = "recebimento_fiado";
    public static final String RECEBIMENTO_FIADO_CANCELADO = "recebimento_fiado_cancelado";
    public static final String CAIXA_ABERTO = "caixa_aberto";
    public static final String CAIXA_FECHADO = "caixa_fechado";
}
