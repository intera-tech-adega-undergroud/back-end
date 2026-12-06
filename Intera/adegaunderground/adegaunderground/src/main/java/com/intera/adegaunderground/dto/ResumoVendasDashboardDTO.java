package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Resumo de vendas do dashboard num período e escopo. Faturamento: só vendas CONCLUIDA, pelo total GRAVADO.
 * {@code faturamentoLiquido} (bruto − devoluções) é o campo principal. {@code devolucoes} soma as devoluções
 * parciais pela data DA DEVOLUÇÃO (no escopo CAIXA, as feitas naquele caixa).
 * {@code formasPagamento}: valor aplicado (líquido de troco) por forma, sem o fiado, que vem em {@code fiado};
 * soma das formas + fiado + semFormaRegistrada = faturamentoBruto.
 * {@code quantidadeCanceladas}: vendas canceladas com data de venda no período.
 * {@code serie}: por HORA quando o período é um único dia, por DIA nos demais; todos os baldes, inclusive vazios.
 * Acrescentados no fim (lucro bruto, migration 020): {@code quantidadeItensLiquida} = quantidadeItens − unidades
 * devolvidas no período (pela data da devolução, como {@code devolucoes}; pode ser negativa); {@code coberturaCusto}
 * (0 a 100, null sem movimento) e {@code lucroBrutoEstimado} (só com cobertura 100; senão null) — regra em
 * {@code LucroBrutoEstimado}.
 */
public record ResumoVendasDashboardDTO(
        EscopoDashboardDTO escopo,
        LocalDate dataInicio,
        LocalDate dataFim,
        BigDecimal faturamentoBruto,
        BigDecimal devolucoes,
        BigDecimal faturamentoLiquido,
        long quantidadeVendas,
        long quantidadeItens,
        long quantidadeCanceladas,
        List<TotalFormaPagamentoDTO> formasPagamento,
        BigDecimal fiado,
        BigDecimal semFormaRegistrada,
        String granularidadeSerie,
        List<PontoSerieDashboardDTO> serie,
        long quantidadeItensLiquida,
        BigDecimal coberturaCusto,
        BigDecimal lucroBrutoEstimado
) {
    /** Sem os campos do lucro bruto: itens líquidos = itens; cobertura e lucro null. */
    public ResumoVendasDashboardDTO(EscopoDashboardDTO escopo, LocalDate dataInicio, LocalDate dataFim,
                                    BigDecimal faturamentoBruto, BigDecimal devolucoes, BigDecimal faturamentoLiquido,
                                    long quantidadeVendas, long quantidadeItens, long quantidadeCanceladas,
                                    List<TotalFormaPagamentoDTO> formasPagamento, BigDecimal fiado,
                                    BigDecimal semFormaRegistrada, String granularidadeSerie,
                                    List<PontoSerieDashboardDTO> serie) {
        this(escopo, dataInicio, dataFim, faturamentoBruto, devolucoes, faturamentoLiquido, quantidadeVendas,
                quantidadeItens, quantidadeCanceladas, formasPagamento, fiado, semFormaRegistrada, granularidadeSerie,
                serie, quantidadeItens, null, null);
    }

    public static final String HORA = "HORA";
    public static final String DIA = "DIA";
}
