package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record FuncionarioEdicaoDTO(

        @NotBlank(message = "Nome é obrigatório")
        @Size(max = 60, message = "Nome deve ter no máximo 60 caracteres")
        String nome,

        @NotBlank(message = "Sobrenome é obrigatório")
        @Size(max = 60, message = "Sobrenome deve ter no máximo 60 caracteres")
        String sobrenome,

        @NotBlank(message = "E-mail é obrigatório")
        @Email(message = "E-mail inválido")
        String email,

        @NotBlank(message = "Telefone é obrigatório")
        @Pattern(regexp = "^\\(?\\d{2}\\)?\\s?\\d{4,5}-?\\d{4}$", message = "Telefone inválido")
        String celular,

        @NotEmpty(message = "Selecione pelo menos uma permissão")
        List<@NotBlank String> permissoes
) {
}
