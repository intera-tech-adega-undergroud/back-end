package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Promocao;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Promoção. {@code vigente} = ativa e dentro da vigência agora (relógio do servidor). */
public record PromocaoDTO(
        Integer id,
        String nome,
        String alvo,
        Integer idProduto,
        String produto,
        Integer idCategoria,
        String categoria,
        String tipoBeneficio,
        BigDecimal valor,
        LocalDateTime inicioVigencia,
        LocalDateTime fimVigencia,
        boolean ativo,
        boolean vigente,
        Integer idCriador,
        String criador,
        LocalDateTime criadoEm
) {
    public static PromocaoDTO de(Promocao p, LocalDateTime agora) {
        return new PromocaoDTO(p.getIdPromocao(), p.getNome(), p.getAlvo().name(),
                p.getProduto() == null ? null : p.getProduto().getIdProduto(),
                p.getProduto() == null ? null : p.getProduto().getNome(),
                p.getCategoria() == null ? null : p.getCategoria().getIdCategoria(),
                p.getCategoria() == null || p.getCategoria().getCategoria() == null ? null
                        : p.getCategoria().getCategoria().name(),
                p.getTipoBeneficio(), p.getValor(), p.getInicioVigencia(), p.getFimVigencia(),
                Boolean.TRUE.equals(p.getAtivo()), p.vigenteEm(agora),
                p.getCriador() == null ? null : p.getCriador().getIdFuncionario(),
                p.getCriador() == null ? null : p.getCriador().getNomeUsuario(),
                p.getCriadoEm());
    }
}
