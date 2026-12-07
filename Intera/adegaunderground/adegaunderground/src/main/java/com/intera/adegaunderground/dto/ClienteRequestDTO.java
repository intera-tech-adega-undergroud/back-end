package com.intera.adegaunderground.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * Corpo de POST e PUT /clientes. {@code saldoDevedor} nunca vem da API: se o corpo trouxer, é ignorado (o cadastro
 * nasce com 0 e só venda fiado, recebimento e devolução mexem nele). {@code idCliente} só existe para o cadastro
 * recusá-lo com 400; no PUT o id vem da URL. {@code compraFiado} ausente no cadastro vale false; o PUT não o altera.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ClienteRequestDTO(
        Integer idCliente,

        @NotBlank(message = "Nome é obrigatório")
        String nome,

        @NotBlank(message = "Telefone é obrigatório")
        String telefone,

        @Email(message = "Email inválido")
        String email,

        Boolean compraFiado
) {
}
