package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Funcionario;

import java.util.List;
import java.util.Objects;

public record FuncionarioDetalheDTO(
        Integer id,
        String nome,
        String sobrenome,
        String email,
        String celular,
        boolean ativo,
        List<String> permissoes
) {

    public static FuncionarioDetalheDTO from(Funcionario funcionario, List<String> permissoes) {
        String[] partes = Objects.requireNonNullElse(funcionario.getNomeUsuario(), "")
                .trim()
                .split("\\s+", 2);

        return new FuncionarioDetalheDTO(
                funcionario.getIdFuncionario(),
                partes[0],
                partes.length > 1 ? partes[1] : "",
                funcionario.getEmail(),
                funcionario.getCelular(),
                funcionario.isAtivo(),
                permissoes
        );
    }
}
