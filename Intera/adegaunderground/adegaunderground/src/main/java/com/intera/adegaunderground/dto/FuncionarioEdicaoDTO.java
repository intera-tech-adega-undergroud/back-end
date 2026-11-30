package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/** E-mail e CPF não mudam aqui: o e-mail identifica o usuário no token. */
public record FuncionarioEdicaoDTO(

        @NotBlank(message = "Nome é obrigatório")
        @Size(max = 45, message = "Nome deve ter no máximo 45 caracteres")
        String nome,

        @NotBlank(message = "Telefone é obrigatório")
        @Pattern(regexp = "^\\(?\\d{2}\\)?\\s?\\d{4,5}-?\\d{4}$", message = "Telefone inválido")
        String celular,

        @NotEmpty(message = "Selecione pelo menos uma permissão")
        List<@NotBlank String> permissoes
) {
}
