package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.repository.ResumoCaixa;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Caixa. No fechamento vêm preenchidos o resumo da vw_caixa_resumo (recebimentos, entradas, sangrias,
 * devoluções) e {@code pagamentos}, o total por forma de pagamento. Na listagem de caixas abertos o
 * resumo vem nulo e {@code pagamentos} vazio.
 */
public record CaixaDTO(
        Integer id,
        Integer idResponsavel,
        String responsavel,
        LocalDateTime abertoEm,
        BigDecimal fundoInicial,
        String status,
        LocalDateTime fechadoEm,
        BigDecimal valorEsperado,
        BigDecimal valorContado,
        BigDecimal diferenca,
        BigDecimal recebimentosDinheiro,
        BigDecimal recebimentosEletronicos,
        BigDecimal entradasAdicionais,
        BigDecimal sangrias,
        BigDecimal devolucoesDinheiro,
        List<TotalFormaPagamentoDTO> pagamentos
) {
    public static CaixaDTO de(Caixa c) {
        return de(c, null, List.of());
    }

    public static CaixaDTO de(Caixa c, ResumoCaixa r, List<TotalFormaPagamentoDTO> pagamentos) {
        return new CaixaDTO(
                c.getIdCaixa(),
                c.getResponsavel().getIdFuncionario(),
                c.getResponsavel().getNomeUsuario(),
                c.getAbertoEm(),
                c.getFundoInicial(),
                c.getStatus().name(),
                c.getFechadoEm(),
                c.getValorEsperado(),
                c.getValorContado(),
                c.getDiferenca(),
                r == null ? null : r.getRecebimentosDinheiro(),
                r == null ? null : r.getRecebimentosEletronicos(),
                r == null ? null : r.getEntradasAdicionais(),
                r == null ? null : r.getSangrias(),
                r == null ? null : r.getDevolucoesDinheiro(),
                pagamentos
        );
    }
}
