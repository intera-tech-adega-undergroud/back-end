package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.DescontoTipo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * Venda. {@code idCaixa} é obrigatório. {@code idFuncionario} é o responsável pela venda; sem ele vale o
 * usuário logado (o executor é sempre o usuário logado). Os campos {@code descontoTipo}, {@code descontoValor}, {@code idFuncionarioDesconto}
 * e {@code pagamentos} são opcionais: sem eles a venda segue o formato antigo (uma forma de pagamento,
 * sem desconto).
 */
public record VendaDTO(
        @NotNull(message = "Informe o caixa da venda") @Positive Integer idCaixa,
        @Positive Integer idFuncionario,
        @Positive Integer idCliente,
        @NotBlank String formaPagamento,
        @NotNull Boolean pago,
        @NotEmpty List<@NotNull @Valid ItemVendaDTO> itens,
        DescontoTipo descontoTipo,
        @PositiveOrZero BigDecimal descontoValor,
        @Positive Integer idFuncionarioDesconto,
        List<@NotNull @Valid PagamentoDTO> pagamentos
) {
}
