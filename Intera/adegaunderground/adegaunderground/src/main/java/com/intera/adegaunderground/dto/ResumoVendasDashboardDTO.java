package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Resumo de vendas do dashboard num período e escopo. Só vendas CONCLUIDA (canceladas ficam de fora), pelo
 * total GRAVADO na venda. {@code devolucoes} soma as devoluções parciais pela data DA DEVOLUÇÃO (no caixa da
 * devolução, no escopo CAIXA); {@code faturamentoLiquido} = bruto − devoluções.
 * {@code formasPagamento}: valor aplicado (líquido de troco) por forma, sem o fiado, que vem em {@code fiado}.
 * {@code semFormaRegistrada}: total das vendas antigas sem a divisão do pagamento (fecha a conta com o bruto:
 * soma das formas + fiado + semFormaRegistrada = faturamentoBruto).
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
        List<TotalFormaPagamentoDTO> formasPagamento,
        BigDecimal fiado,
        BigDecimal semFormaRegistrada
) {
}
