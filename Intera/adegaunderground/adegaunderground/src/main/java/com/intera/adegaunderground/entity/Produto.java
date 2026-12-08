package com.intera.adegaunderground.entity;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "tbl_produto")
@Schema(description = "Representa um produto da adega (bebidas, itens ou combos)")
public class Produto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Schema(description = "ID do produto", example = "1")
    private Integer idProduto;

    @Schema(description = "Nome do produto", example = "Cerveja Heineken")
    private String nome;

    @Column(nullable = false, precision = 7, scale = 2)
    @Schema(description = "Preço do produto", example = "12.50")
    private BigDecimal preco;

    @Schema(description = "Indica se o produto está ativo", example = "true")
    private Boolean ativo;

    //@Enumerated(EnumType.STRING)
    @Schema(description = "Tipo de embalagem do produto", example = "LATA")
    private Embalagem embalagem;

    @Schema(description = "Volume do produto em ml (para bebidas)", example = "350")
    private Integer volumeMl;

    @Schema(description = "Quantidade mínima em estoque para alerta", example = "10")
    private Integer qtdMinimo;

    @Schema(description = "Quantidade atual em unidades no estoque", example = "50")
    private Integer qtdUnidade;

    @Schema(description = "Valor de compra do produto", example = "2.50")
    private Integer valorCompra;

    /** URL (http/https) da imagem do produto; tbl_produto.imagem é VARCHAR(255) NULL (migration 010). */
    @Column(name = "imagem", length = 255)
    @Schema(description = "URL da imagem do produto (http/https)", example = "https://cdn.exemplo.com/heineken.png")
    private String imagem;

    @Column(name = "custo_unitario", precision = 10, scale = 2)
    @Schema(description = "Custo unitário de compra (em reais, com centavos)", example = "2.50")
    private BigDecimal custoUnitario;

    /** Controle de concorrência otimista (coluna versao). */
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Version
    private Integer versao;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(name = "preco_alterado_por")
    private Integer precoAlteradoPor;

    @ManyToOne
    @JoinColumn(name = "id_categoria")
    @Schema(description = "Categoria do produto")
    private Categoria categoria;

    @ManyToOne
    @JoinColumn(name = "id_produto_pai")
    private Produto produtoPai;

    public Integer getIdProduto() {
        return idProduto;
    }

    public void setIdProduto(Integer idProduto) {
        this.idProduto = idProduto;
    }

    public String getNome() {
        return nome;
    }

    public void setNome(String nome) {
        this.nome = nome;
    }

    public BigDecimal getPreco() {
        return preco;
    }

    public void setPreco(BigDecimal preco) {
        this.preco = preco;
    }

    public Boolean getAtivo() {
        return ativo;
    }

    public void setAtivo(Boolean ativo) {
        this.ativo = ativo;
    }

    public Embalagem getEmbalagem() {
        return embalagem;
    }

    public void setEmbalagem(Embalagem embalagem) {
        this.embalagem = embalagem;
    }

    public Integer getVolumeMl() {
        return volumeMl;
    }

    public void setVolumeMl(Integer volumeMl) {
        this.volumeMl = volumeMl;
    }

    public Categoria getCategoria() {
        return categoria;
    }

    public void setCategoria(Categoria categoria) {
        this.categoria = categoria;
    }

    public Integer getQtdMinimo() {
        return qtdMinimo;
    }

    public void setQtdMinimo(Integer qtdMinimo) {
        this.qtdMinimo = qtdMinimo;
    }

    public Integer getQtdUnidade() {
        return qtdUnidade;
    }

    public void setQtdUnidade(Integer qtdUnidade) {
        this.qtdUnidade = qtdUnidade;
    }

    public Integer getValorCompra() {
        return valorCompra;
    }

    public void setValorCompra(Integer valorCompra) {
        this.valorCompra = valorCompra;
    }

    public Produto getProdutoPai() {
        return produtoPai;
    }

    public void setProdutoPai(Produto produtoPai) {
        this.produtoPai = produtoPai;
    }

    public String getImagem() { return imagem; }
    public void setImagem(String imagem) { this.imagem = imagem; }

    /** Só leitura, para o front da main: mesmo valor de "imagem" (sem coluna nem campo próprios). */
    @com.fasterxml.jackson.annotation.JsonGetter("imagemUrl")
    @Schema(description = "Alias de leitura de imagem", accessMode = Schema.AccessMode.READ_ONLY)
    public String getImagemUrl() { return imagem; }

    public BigDecimal getCustoUnitario() { return custoUnitario; }
    public void setCustoUnitario(BigDecimal custoUnitario) { this.custoUnitario = custoUnitario; }

    /** Quem alterou o preço; o trigger de histórico lê e zera esta coluna. */
    public Integer getPrecoAlteradoPor() { return precoAlteradoPor; }
    public void setPrecoAlteradoPor(Integer precoAlteradoPor) { this.precoAlteradoPor = precoAlteradoPor; }
}
