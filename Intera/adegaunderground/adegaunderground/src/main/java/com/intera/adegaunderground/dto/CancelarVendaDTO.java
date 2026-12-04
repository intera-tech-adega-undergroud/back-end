package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Cancelamento total da venda. {@code idCaixa} é o caixa aberto de onde sai a devolução em dinheiro;
 * obrigatório só quando a venda teve parte paga em dinheiro.
 */
public record CancelarVendaDTO(
        @NotBlank(message = "Informe o motivo do cancelamento") @Size(max = 255) String motivo,
        @Positive Integer idCaixa
) {
}
