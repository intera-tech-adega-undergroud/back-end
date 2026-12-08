package com.intera.adegaunderground.entity;

import java.util.List;

import static com.intera.adegaunderground.entity.PermissaoCodigo.*;

/**
 * Perfis são apenas atalhos de cadastro: cada um é um conjunto pronto de permissões.
 * O acesso real continua sendo decidido pelas permissões individuais gravadas no funcionário.
 */
public enum PerfilAcesso {

    VENDEDOR("Vendedor", List.of(PRODUTOS_VER, ESTOQUE_VER, VENDAS_REGISTRAR, VENDAS_HISTORICO,
            VENDAS_ATRIBUIR)),
    ADMINISTRADOR("Administrador", PermissaoCodigo.TODAS);

    private final String nome;
    private final List<String> permissoes;

    PerfilAcesso(String nome, List<String> permissoes) {
        this.nome = nome;
        this.permissoes = permissoes;
    }

    public String getNome() {
        return nome;
    }

    public List<String> getPermissoes() {
        return permissoes;
    }
}
