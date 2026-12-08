package com.intera.adegaunderground.dto;

import java.util.List;

public record PerfilAcessoDTO(String codigo, String nome, List<String> permissoes) {
}
