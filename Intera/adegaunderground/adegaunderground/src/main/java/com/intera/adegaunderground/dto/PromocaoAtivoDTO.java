package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.NotNull;

/** Corpo de PATCH /promocoes/{id}/ativo. */
public record PromocaoAtivoDTO(@NotNull Boolean ativo) {
}
