package com.intera.adegaunderground.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Resposta de POST /drinks/{id}/baixas: o que saiu de cada ingrediente. {@code medida} ML: {@code quantidade} em ml
 * (já multiplicada pelo nº de drinks) e saldos nulos; UNIDADES: unidades e saldo do produto antes/depois.
 */
public record BaixaDrinkDTO(
        ProdutoRef drink,
        String tipo,
        int quantidade,
        String motivo,
        Responsavel responsavel,
        LocalDateTime criadoEm,
        List<Ingrediente> ingredientes
) {

    public record ProdutoRef(Integer idProduto, String nome) {
    }

    public record Responsavel(String nome) {
    }

    public record Ingrediente(ProdutoRef produto, String medida, int quantidade, Integer saldoAnterior,
                              Integer saldoPosterior) {
    }
}
