package com.intera.adegaunderground.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Uma linha do histórico de vendas. Valores gravados na venda (nunca o cadastro atual do produto).
 * {@code formaPagamento} resume a divisão do pagamento (ex.: "Dinheiro + Pix"); em venda antiga, sem a
 * divisão registrada, vem o texto legado da venda (pode ser nulo). O detalhe fica em GET /eventos/{id}.
 */
public record VendaHistoricoDTO(
        Integer id,
        LocalDateTime dataHora,
        String status,
        Integer idResponsavel,
        String responsavel,
        Integer idCaixa,
        BigDecimal total,
        String formaPagamento,
        Boolean valoresEstimados
) {
}
