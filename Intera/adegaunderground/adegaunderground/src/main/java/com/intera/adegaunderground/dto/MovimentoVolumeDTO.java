package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.MovimentoVolume;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Um movimento de ml de uma garrafa (movimento_volume). {@code mlDelta} é negativo nas saídas (VENDA, AMOSTRA,
 * PERDA), zero na ABERTURA, positivo no CANCELAMENTO e com qualquer sinal no AJUSTE. {@code idProdutoVendido}
 * e {@code idEvento} só nas vendas e cancelamentos (na perda/amostra de drink, {@code idProdutoVendido} é o
 * drink); {@code funcionario} é o nome de quem registrou. {@code custoTotal}: valor em R$ congelado na gravação,
 * só em PERDA e AMOSTRA (nulo nos demais tipos e quando a garrafa não tinha custo ou volume).
 */
public record MovimentoVolumeDTO(
        Integer id,
        Integer idUnidadeBebida,
        String tipo,
        Integer mlDelta,
        Integer mlAnterior,
        Integer mlPosterior,
        Integer idProdutoVendido,
        Integer idEvento,
        Integer idFuncionario,
        String funcionario,
        String motivo,
        LocalDateTime criadoEm,
        BigDecimal custoTotal
) {
    public static MovimentoVolumeDTO de(MovimentoVolume m, String funcionario) {
        return new MovimentoVolumeDTO(m.getId(), m.getIdUnidadeBebida(), m.getTipo().name(), m.getMlDelta(),
                m.getMlAnterior(), m.getMlPosterior(), m.getIdProdutoVendido(), m.getIdEvento(),
                m.getIdFuncionario(), funcionario, m.getMotivo(), m.getCriadoEm(), m.getCustoTotal());
    }
}
