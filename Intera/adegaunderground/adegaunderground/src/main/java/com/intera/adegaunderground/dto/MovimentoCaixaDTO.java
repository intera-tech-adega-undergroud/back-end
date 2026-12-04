package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.MovimentoCaixa;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record MovimentoCaixaDTO(
        Integer id,
        Integer idCaixa,
        String tipo,
        BigDecimal valor,
        String motivo,
        Integer idFuncionario,
        String funcionario,
        Integer idEvento,
        Integer idDevolucao,
        LocalDateTime criadoEm
) {
    public static MovimentoCaixaDTO de(MovimentoCaixa m) {
        return new MovimentoCaixaDTO(
                m.getIdMovimentoCaixa(),
                m.getCaixa().getIdCaixa(),
                m.getTipo().name(),
                m.getValor(),
                m.getMotivo(),
                m.getFuncionario().getIdFuncionario(),
                m.getFuncionario().getNomeUsuario(),
                m.getIdEvento(),
                m.getIdDevolucao(),
                m.getCriadoEm()
        );
    }
}
