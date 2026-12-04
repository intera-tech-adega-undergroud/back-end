package com.intera.adegaunderground.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

/**
 * Item de uma devolução parcial. {@code retornaEstoque} é escolhido por item (o mesmo produto pode ter uma
 * linha que volta ao estoque e outra que não volta, ex.: avariado).
 */
@Entity
@Table(name = "devolucao_item")
public class DevolucaoItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_devolucao_item")
    private Integer idDevolucaoItem;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "id_devolucao", nullable = false)
    private Devolucao devolucao;

    @Column(name = "id_produto", nullable = false)
    private Integer idProduto;

    @Column(nullable = false)
    private Integer quantidade;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal valor;

    @Column(name = "retorna_estoque", nullable = false)
    private Boolean retornaEstoque;

    public Integer getIdDevolucaoItem() { return idDevolucaoItem; }
    public void setIdDevolucaoItem(Integer idDevolucaoItem) { this.idDevolucaoItem = idDevolucaoItem; }
    public Devolucao getDevolucao() { return devolucao; }
    public void setDevolucao(Devolucao devolucao) { this.devolucao = devolucao; }
    public Integer getIdProduto() { return idProduto; }
    public void setIdProduto(Integer idProduto) { this.idProduto = idProduto; }
    public Integer getQuantidade() { return quantidade; }
    public void setQuantidade(Integer quantidade) { this.quantidade = quantidade; }
    public BigDecimal getValor() { return valor; }
    public void setValor(BigDecimal valor) { this.valor = valor; }
    public Boolean getRetornaEstoque() { return retornaEstoque; }
    public void setRetornaEstoque(Boolean retornaEstoque) { this.retornaEstoque = retornaEstoque; }
}
