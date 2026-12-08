package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

/**
 * Corpo de POST /fiados/pagamento (D-T). {@code formaPagamento}: código (DINHEIRO, PIX, DEBITO, CREDITO) ou o texto
 * antigo do front ("Dinheiro", "Cartão de Crédito"...); FIADO não é aceito. {@code idCaixa} opcional: sem ele, usa o
 * caixa aberto do usuário logado. {@code observacao} opcional (vai para tbl_evento.descricao).
 */
public record PagamentoFiadoDTO(
        @NotNull @Positive Integer idCliente,
        @NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal valorPagamento,
        @NotBlank @Size(max = 45) String formaPagamento,
        @Positive Integer idCaixa,
        @Size(max = 255) String observacao
) {
}
