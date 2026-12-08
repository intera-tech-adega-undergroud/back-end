package com.intera.adegaunderground.entity;

import java.io.Serializable;
import java.util.Objects;

public class EventoComboItemPK implements Serializable {
    private Integer idEvento;
    private Integer idCombo;
    private Integer idComponente;

    public EventoComboItemPK() {
    }

    public EventoComboItemPK(Integer idEvento, Integer idCombo, Integer idComponente) {
        this.idEvento = idEvento;
        this.idCombo = idCombo;
        this.idComponente = idComponente;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof EventoComboItemPK that)) return false;
        return Objects.equals(idEvento, that.idEvento) && Objects.equals(idCombo, that.idCombo)
                && Objects.equals(idComponente, that.idComponente);
    }

    @Override
    public int hashCode() {
        return Objects.hash(idEvento, idCombo, idComponente);
    }
}
