package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.OrigemPreco;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Uma alteração de preço do produto. {@code precoAnterior} é nulo na linha INICIAL; {@code idFuncionario} e
 * {@code funcionario} são nulos nas origens INICIAL e BANCO (o banco não sabe quem alterou).
 */
public record HistoricoPrecoDTO(
        BigDecimal precoAnterior,
        BigDecimal precoNovo,
        Integer idFuncionario,
        String funcionario,
        LocalDateTime alteradoEm,
        OrigemPreco origem
) {
}
