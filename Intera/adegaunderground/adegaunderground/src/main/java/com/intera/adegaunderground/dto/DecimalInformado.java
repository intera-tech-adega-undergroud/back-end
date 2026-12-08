package com.intera.adegaunderground.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.math.BigDecimal;

/**
 * Valor monetário opcional que distingue "campo ausente" de "null explícito" no JSON (usado no PUT parcial):
 * campo ausente = o componente do DTO fica {@code null} (mantém o valor atual); {@code null} explícito =
 * {@code DecimalInformado(null)} (limpa); número = {@code DecimalInformado(valor)}. Mesma validação do preço:
 * ≥ 0 e até 2 casas (DECIMAL(10,2) → 8 dígitos inteiros).
 */
@JsonDeserialize(using = DecimalInformado.Desserializador.class)
public record DecimalInformado(@DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal valor) {

    static class Desserializador extends ValueDeserializer<DecimalInformado> {
        @Override
        public DecimalInformado deserialize(JsonParser p, DeserializationContext ctxt) {
            // Mesma conversão do BigDecimal comum (número ou texto numérico), para aceitar o que o preço aceita.
            return new DecimalInformado(ctxt.readValue(p, BigDecimal.class));
        }

        /** {@code "campo": null} → informado, sem valor (limpa). */
        @Override
        public DecimalInformado getNullValue(DeserializationContext ctxt) {
            return new DecimalInformado(null);
        }

        /** Campo ausente → null no DTO (mantém). */
        @Override
        public Object getAbsentValue(DeserializationContext ctxt) {
            return null;
        }
    }
}
