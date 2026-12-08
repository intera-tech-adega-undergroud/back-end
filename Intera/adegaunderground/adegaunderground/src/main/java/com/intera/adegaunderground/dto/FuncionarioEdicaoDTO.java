package com.intera.adegaunderground.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * E-mail e CPF não mudam aqui: o e-mail identifica o usuário no token. O front da main envia "email" no JSON;
 * o campo é aceito e ignorado. "sobrenome" é opcional: quando vem, o nome gravado vira "nome sobrenome"
 * (limite de 45 caracteres de tbl_funcionario.nome_usuario, validado no serviço).
 */
@JsonIgnoreProperties({"email"})
public record FuncionarioEdicaoDTO(

        @NotBlank(message = "Nome é obrigatório")
        @Size(max = 45, message = "Nome deve ter no máximo 45 caracteres")
        String nome,

        @NotBlank(message = "Telefone é obrigatório")
        @Pattern(regexp = "^\\(?\\d{2}\\)?\\s?\\d{4,5}-?\\d{4}$", message = "Telefone inválido")
        String celular,

        @NotEmpty(message = "Selecione pelo menos uma permissão")
        List<@NotBlank String> permissoes,

        @Size(max = 60, message = "Sobrenome deve ter no máximo 60 caracteres")
        String sobrenome
) {

    /** Formato original (sem sobrenome). */
    public FuncionarioEdicaoDTO(String nome, String celular, List<String> permissoes) {
        this(nome, celular, permissoes, null);
    }
}
