package com.intera.adegaunderground.entity;

import jakarta.persistence.*;

/**
 * Composição do combo ou do DRINK gravada na venda (migration 019, item 15; ml na 022): quanto de cada
 * componente saiu por combo/drink e no total. A devolução parcial usa esta fotografia, não o cadastro atual.
 * <ul>
 *   <li>Linha em unidades: {@code quantidadeMl} nulo, {@code quantidadePorCombo} = unidades por combo/drink,
 *       {@code quantidadeTotal} = unidades × combos/drinks vendidos.</li>
 *   <li>Linha em ml (só DRINK): {@code quantidadePorCombo} = 1 (uma porção), {@code quantidadeMl} = ml por drink,
 *       {@code quantidadeTotal} = drinks vendidos; ml total = quantidadeMl × quantidadeTotal.</li>
 * </ul>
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

    @Column(name = "quantidade_ml")
    private Integer quantidadeMl;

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

    /** Linha em ml do DRINK: {@code quantidadeMl} ml por drink ({@code quantidadePorCombo} = 1). */
    public EventoComboItem(Integer idEvento, Integer idCombo, Integer idComponente, Integer quantidadePorCombo,
                           Integer quantidadeTotal, Integer quantidadeMl) {
        this(idEvento, idCombo, idComponente, quantidadePorCombo, quantidadeTotal);
        this.quantidadeMl = quantidadeMl;
    }

    public Integer getIdEvento() { return idEvento; }
    public Integer getIdCombo() { return idCombo; }
    public Integer getIdComponente() { return idComponente; }
    public Integer getQuantidadePorCombo() { return quantidadePorCombo; }
    public Integer getQuantidadeTotal() { return quantidadeTotal; }
    public Integer getQuantidadeMl() { return quantidadeMl; }
}
