package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.repository.DescontosCaixa;
import com.intera.adegaunderground.repository.ResumoCaixa;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Caixa. No fechamento vêm preenchidos o resumo da vw_caixa_resumo (recebimentos, entradas, sangrias,
 * devoluções) e {@code pagamentos}, o total por forma de pagamento. Na listagem de caixas abertos o
 * resumo vem nulo e {@code pagamentos} vazio. {@code totalDescontos} e {@code quantidadeVendasComDesconto}
 * (vendas CONCLUIDAS do caixa) acompanham o resumo: preenchidos no fechamento, no relatório e na listagem
 * paginada (zero quando não houve desconto); nulos na abertura e em /caixas/abertos.
 * Desde a migration 016, {@code recebimentosDinheiro}/{@code recebimentosEletronicos} e {@code pagamentos} são só
 * de vendas; o fiado recebido no caixa (não cancelado) vem em {@code recebimentosFiadoDinheiro} e
 * {@code recebimentosFiadoEletronicos}. {@code valorEsperado} vem da view e já soma o fiado em dinheiro uma vez.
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
        BigDecimal recebimentosFiadoDinheiro,
        BigDecimal recebimentosFiadoEletronicos,
        BigDecimal totalDescontos,
        Long quantidadeVendasComDesconto,
        List<TotalFormaPagamentoDTO> pagamentos
) {
    public static CaixaDTO de(Caixa c) {
        return de(c, null, null, List.of());
    }

    /** {@code d} nulo deixa os descontos nulos (mesma regra do resumo: só vem preenchido onde o resumo vem). */
    public static CaixaDTO de(Caixa c, ResumoCaixa r, DescontosCaixa d, List<TotalFormaPagamentoDTO> pagamentos) {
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
                r == null ? null : r.getRecebimentosFiadoDinheiro(),
                r == null ? null : r.getRecebimentosFiadoEletronicos(),
                d == null ? null : d.totalDescontos(),
                d == null ? null : d.quantidadeVendasComDesconto(),
                pagamentos
        );
    }
}
