package com.intera.adegaunderground.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Embalagem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record ProdutoRequestDTO(
        @NotBlank @Size(max = 255) String nome,
        @NotNull @DecimalMin("0.00") @Digits(integer = 5, fraction = 2) BigDecimal preco,
        @NotNull Embalagem embalagem,
        /** Volume em ml (≥ 0). Obrigatório, exceto em DRINK (opcional: o drink é definido pela composição em
         *  /combos). Em BEBIDA_FRACIONADA é o volume da dose e precisa ser > 0. */
        @PositiveOrZero Integer volumeMl,
        @NotNull @PositiveOrZero Integer qtdMinima,
        @NotNull Integer qtdUnidade,
        @NotNull CategoriaBebida categoria,
        /** URL http/https da imagem (até 255, tamanho de tbl_produto.imagem). Ausente = mantém; "" = remove.
         *  Aceita também "imagemUrl" (nome usado pelo front da main). */
        @JsonAlias("imagemUrl") @Size(max = 255) String imagem,
        /** Só no PUT: true reativa (produtos_criar); false exclui (exige produtos_excluir). Ausente = mantém. */
        Boolean ativo,
        /** Custo unitário (≥ 0, até 2 casas). POST: ausente ou null = sem custo. PUT: ausente = mantém; null = limpa. */
        @Valid DecimalInformado custoUnitario,
        /** Garrafa de origem (BEBIDA_UNIDADE) da dose. Obrigatório em BEBIDA_FRACIONADA; recusado (400) nas demais
         *  categorias, inclusive DRINK (ingredientes do drink vão na composição, PUT /combos/{id}/componentes).
         *  O PUT não apaga vínculo antigo gravado pelo seed em drinks/combos. */
        Integer idProdutoPai
) {
}
