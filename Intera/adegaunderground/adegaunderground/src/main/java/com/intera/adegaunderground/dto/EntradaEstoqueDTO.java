package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class EntradaEstoqueDTO {

    @NotNull
    @Min(1)
    private Integer quantidade;

    /** Opcional (D-R): vai para movimento_estoque.motivo. Vazio = sem motivo. */
    @Size(max = 255)
    private String motivo;

    public Integer getQuantidade() {
        return quantidade;
    }

    public void setQuantidade(Integer quantidade) {
        this.quantidade = quantidade;
    }

    public String getMotivo() {
        return motivo;
    }

    public void setMotivo(String motivo) {
        this.motivo = motivo;
    }
}
