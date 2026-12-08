package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.NotBlank;

/** Troca da própria senha (PATCH /funcionarios/me/senha). O usuário vem do token, nunca do corpo. */
public record TrocarSenhaDTO(

        @NotBlank(message = "Senha atual é obrigatória")
        String senhaAtual,

        @PoliticaSenha
        String novaSenha
) {
    /** Sem as senhas: o toString padrão do record as exporia num log. */
    @Override
    public String toString() {
        return "TrocarSenhaDTO[senhaAtual=***, novaSenha=***]";
    }
}
