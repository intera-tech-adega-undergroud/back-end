package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Funcionario;

import java.util.List;
import java.util.Objects;

/**
 * Formato do front da main. "nome"/"sobrenome" são o nome gravado dividido no primeiro espaço;
 * "nomeCompleto" é o nome gravado inteiro (o mesmo "nome" de FuncionarioResponseDTO).
 */
public record FuncionarioDetalheDTO(
        Integer id,
        String nome,
        String sobrenome,
        String email,
        String celular,
        boolean ativo,
        List<String> permissoes,
        String nomeCompleto
) {

    public static FuncionarioDetalheDTO from(Funcionario funcionario, List<String> permissoes) {
        String nomeCompleto = Objects.requireNonNullElse(funcionario.getNomeUsuario(), "").trim();
        String[] partes = nomeCompleto.split("\\s+", 2);

        return new FuncionarioDetalheDTO(
                funcionario.getIdFuncionario(),
                partes[0],
                partes.length > 1 ? partes[1] : "",
                funcionario.getEmail(),
                funcionario.getCelular(),
                // Cadastros anteriores ao campo ativo (null) contam como ativos.
                !Boolean.FALSE.equals(funcionario.getAtivo()),
                permissoes,
                nomeCompleto
        );
    }
}
