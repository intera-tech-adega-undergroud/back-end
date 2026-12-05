package com.intera.adegaunderground.entity;

/** Saídas de ml registradas à mão (POST /unidadesBebidas/{id}/saidas). Subconjunto de TipoMovimentoVolume. */
public enum TipoSaidaVolume {
    AMOSTRA(TipoMovimentoVolume.AMOSTRA),
    PERDA(TipoMovimentoVolume.PERDA);

    private final TipoMovimentoVolume movimento;

    TipoSaidaVolume(TipoMovimentoVolume movimento) {
        this.movimento = movimento;
    }

    public TipoMovimentoVolume movimento() {
        return movimento;
    }
}
