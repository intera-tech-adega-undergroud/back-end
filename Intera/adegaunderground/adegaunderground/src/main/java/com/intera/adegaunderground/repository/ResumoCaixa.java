package com.intera.adegaunderground.repository;

import java.math.BigDecimal;

/** Linha da vw_caixa_resumo (projeção da consulta nativa; os aliases da consulta casam com os getters). */
public interface ResumoCaixa {
    Integer getIdCaixa();
    BigDecimal getRecebimentosDinheiro();
    BigDecimal getRecebimentosEletronicos();
    BigDecimal getEntradasAdicionais();
    BigDecimal getSangrias();
    BigDecimal getDevolucoesDinheiro();
    BigDecimal getValorEsperado();
}
