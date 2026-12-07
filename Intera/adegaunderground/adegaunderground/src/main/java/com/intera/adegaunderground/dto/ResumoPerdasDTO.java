package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Resposta de GET /estoque/perdas/resumo: valor em R$ das perdas e amostras no período, somando os DOIS livros
 * (movimento_estoque, em unidades, e movimento_volume, em ml).
 * <ul>
 *   <li>{@code total}: soma dos {@code custoTotal} não nulos (2 casas; 0,00 se não houver nenhum).</li>
 *   <li>{@code registros}: nº de MOVIMENTOS (linhas dos livros) PERDA/AMOSTRA, não de ocorrências. Uma perda de
 *       drink gera uma linha por ingrediente (e uma por garrafa, se o ml atravessar garrafas); uma saída de
 *       garrafa lacrada gera uma linha de ml.</li>
 *   <li>{@code registrosComCusto}: quantos desses movimentos têm valor; os demais (sem custo confiável na hora da
 *       gravação, ou anteriores à migration 023) não entram no {@code total}.</li>
 *   <li>{@code porTipo}: sempre PERDA e AMOSTRA, nessa ordem, com os mesmos campos.</li>
 * </ul>
 * {@code dataInicio}/{@code dataFim} repetem o filtro pedido (nulos = sem limite).
 */
public record ResumoPerdasDTO(
        LocalDate dataInicio,
        LocalDate dataFim,
        BigDecimal total,
        long registros,
        long registrosComCusto,
        List<PorTipo> porTipo
) {

    public record PorTipo(String tipo, BigDecimal total, long registros, long registrosComCusto) {
    }
}
