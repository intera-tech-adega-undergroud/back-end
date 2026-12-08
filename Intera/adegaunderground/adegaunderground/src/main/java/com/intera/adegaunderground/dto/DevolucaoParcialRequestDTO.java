package com.intera.adegaunderground.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Devolução parcial. {@code idCaixa}: caixa aberto em que a devolução é feita (pode não ser o da venda).
 * {@code formaReembolso}: código da forma de pagamento (ex.: DINHEIRO, PIX, FIADO). A soma dos
 * {@code itens[].valor} precisa ser igual a {@code valorTotal}.
 */
public record DevolucaoParcialRequestDTO(
        @NotBlank @Size(max = 255) String motivo,
        @NotNull @Positive Integer idCaixa,
        @NotBlank @Size(max = 20) String formaReembolso,
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal valorTotal,
        @NotEmpty List<@NotNull @Valid ItemDevolucaoRequestDTO> itens
) {
}
