package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Produto;

import java.math.BigDecimal;

public record StockProductDTO(
        Integer idProduto,
        String nome,
        BigDecimal preco,
        Boolean ativo,
        String embalagem,
        Integer volumeMl,
        Integer qtdMinimo,
        Integer qtdUnidade,
        Integer valorCompra,
        CategoryDTO categoria,
        String imagem,
        /** Custo unitário de compra (tbl_produto.custo_unitario, R$ com centavos); null quando não informado.
         *  {@code valorCompra} (Integer, legado) continua por compatibilidade. */
        BigDecimal custoUnitario,
        /** Garrafa de origem (tbl_produto.id_produto_pai) e seus nome/volume; null quando não há. */
        Integer idProdutoPai,
        String nomeProdutoPai,
        Integer volumeMlProdutoPai
) {

    public record CategoryDTO(
            Integer idCategoria,
            String categoria
    ) {
    }

    public static StockProductDTO from(Produto produto) {
        var categoria = produto.getCategoria();
        Produto pai = produto.getProdutoPai();

        return new StockProductDTO(
                produto.getIdProduto(),
                produto.getNome(),
                produto.getPreco(),
                produto.getAtivo(),
                produto.getEmbalagem() == null
                        ? null
                        : produto.getEmbalagem().name(),
                produto.getVolumeMl(),
                produto.getQtdMinimo(),
                produto.getQtdUnidade(),
                produto.getValorCompra(),
                categoria == null
                        ? null
                        : new CategoryDTO(
                        categoria.getIdCategoria(),
                        categoria.getCategoria() == null
                                ? null
                                : categoria.getCategoria().name()
                ),
                produto.getImagem(),
                produto.getCustoUnitario(),
                pai == null ? null : pai.getIdProduto(),
                pai == null ? null : pai.getNome(),
                pai == null ? null : pai.getVolumeMl()
        );
    }
}