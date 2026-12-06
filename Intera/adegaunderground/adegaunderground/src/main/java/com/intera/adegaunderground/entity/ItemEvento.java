package com.intera.adegaunderground.entity;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

@Entity
@Table(name = "item_evento")
@IdClass(ItemEventoPK.class)
@Schema(description = "Relaciona produtos a um evento (ex: itens de uma venda)")
public class ItemEvento {

    @Id
    @NotNull(message = "Evento é obrigatório")
    @ManyToOne
    @JoinColumn(name = "id_evento", nullable = false)
    @Schema(description = "Evento associado")
    private Evento evento;

    @Id
    @NotNull(message = "Produto é obrigatório")
    @ManyToOne
    @JoinColumn(name = "id_produto", nullable = false)
    @Schema(description = "Produto associado")
    private Produto produto;

    @NotNull(message = "Quantidade é obrigatória")
    @Min(value = 1, message = "Quantidade mínima é 1")
    @Column(nullable = false)
    @Schema(description = "Quantidade do produto no evento", example = "2")
    private Integer quantidade;

    @Column(name = "preco_unitario", precision = 10, scale = 2)
    @Schema(description = "Preço unitário praticado no momento da venda")
    private BigDecimal precoUnitario;

    @Column(name = "subtotal_item", precision = 10, scale = 2)
    private BigDecimal subtotalItem;

    /** Preço de tabela no momento da venda (018). Item antigo: null. Sem promoção: igual ao preco_unitario. */
    @Column(name = "preco_cheio", precision = 10, scale = 2)
    private BigDecimal precoCheio;

    /** Desconto da promoção na linha: quantidade × (preco_cheio − preco_unitario). 0 sem promoção. */
    @Column(name = "desconto_promocao", nullable = false, precision = 10, scale = 2)
    private BigDecimal descontoPromocao = BigDecimal.ZERO;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_promocao")
    private Promocao promocao;

    /**
     * Custo unitário no momento da venda (020): fotografia gravada ao registrar a venda, nunca recalculada a partir
     * do produto. null = sem custo confiável (venda antiga, produto sem custo, dose/drink, combo com componente sem
     * custo). Fora do JSON (dado de margem).
     */
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(name = "custo_unitario", precision = 10, scale = 2)
    private BigDecimal custoUnitario;

    public BigDecimal getCustoUnitario() { return custoUnitario; }
    public void setCustoUnitario(BigDecimal custoUnitario) { this.custoUnitario = custoUnitario; }

    public BigDecimal getPrecoCheio() { return precoCheio; }
    public void setPrecoCheio(BigDecimal precoCheio) { this.precoCheio = precoCheio; }
    public BigDecimal getDescontoPromocao() { return descontoPromocao; }
    public void setDescontoPromocao(BigDecimal descontoPromocao) { this.descontoPromocao = descontoPromocao; }
    public Promocao getPromocao() { return promocao; }
    public void setPromocao(Promocao promocao) { this.promocao = promocao; }

    public BigDecimal getPrecoUnitario() { return precoUnitario; }
    public void setPrecoUnitario(BigDecimal precoUnitario) { this.precoUnitario = precoUnitario; }
    public BigDecimal getSubtotalItem() { return subtotalItem; }
    public void setSubtotalItem(BigDecimal subtotalItem) { this.subtotalItem = subtotalItem; }

    public Evento getEvento() {
        return evento;
    }

    public void setEvento(Evento evento) {
        this.evento = evento;
    }

    public Produto getProduto() {
        return produto;
    }

    public void setProduto(Produto produto) {
        this.produto = produto;
    }

    public Integer getQuantidade() {
        return quantidade;
    }

    public void setQuantidade(Integer quantidade) {
        this.quantidade = quantidade;
    }
}