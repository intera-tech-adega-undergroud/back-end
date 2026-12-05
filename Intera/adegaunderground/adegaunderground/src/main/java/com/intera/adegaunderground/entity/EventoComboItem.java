package com.intera.adegaunderground.entity;

import jakarta.persistence.*;

/**
 * Composição do combo gravada na venda (migration 019, item 15): quanto de cada componente saiu por combo e no
 * total. A devolução parcial usa esta fotografia, não o cadastro atual do combo.
 */
@Entity
@Table(name = "evento_combo_item")
@IdClass(EventoComboItemPK.class)
public class EventoComboItem {

    @Id
    @Column(name = "id_evento")
    private Integer idEvento;

    @Id
    @Column(name = "id_combo")
    private Integer idCombo;

    @Id
    @Column(name = "id_componente")
    private Integer idComponente;

    @Column(name = "quantidade_por_combo", nullable = false)
    private Integer quantidadePorCombo;

    @Column(name = "quantidade_total", nullable = false)
    private Integer quantidadeTotal;

    public EventoComboItem() {
    }

    public EventoComboItem(Integer idEvento, Integer idCombo, Integer idComponente, Integer quantidadePorCombo,
                           Integer quantidadeTotal) {
        this.idEvento = idEvento;
        this.idCombo = idCombo;
        this.idComponente = idComponente;
        this.quantidadePorCombo = quantidadePorCombo;
        this.quantidadeTotal = quantidadeTotal;
    }

    public Integer getIdEvento() { return idEvento; }
    public Integer getIdCombo() { return idCombo; }
    public Integer getIdComponente() { return idComponente; }
    public Integer getQuantidadePorCombo() { return quantidadePorCombo; }
    public Integer getQuantidadeTotal() { return quantidadeTotal; }
}
