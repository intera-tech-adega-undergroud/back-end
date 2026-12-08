package com.intera.adegaunderground.dto;

import java.time.LocalDateTime;

public record HistoricoVendaDTO(
        Integer idEvento,
        LocalDateTime dataHoraEvento,
        String formaPagamento,
        Boolean pago,
        String cliente,
        String funcionario
) {
}
