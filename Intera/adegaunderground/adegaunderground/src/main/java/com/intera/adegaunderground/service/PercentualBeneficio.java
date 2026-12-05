package com.intera.adegaunderground.service;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** PERCENTUAL: 0 < valor ≤ 100; desconto por unidade = preço × valor / 100, em 2 casas HALF_UP. */
@Component
public class PercentualBeneficio implements BeneficioPromocao {

    public static final String TIPO = "PERCENTUAL";
    private static final BigDecimal CEM = new BigDecimal("100");

    @Override
    public String tipo() {
        return TIPO;
    }

    @Override
    public void validarValor(BigDecimal valor) {
        if (valor == null || valor.signum() <= 0 || valor.compareTo(CEM) > 0) {
            throw new IllegalArgumentException("Promoção percentual: o valor deve ser maior que 0 e no máximo 100.");
        }
    }

    @Override
    public BigDecimal descontoPorUnidade(BigDecimal precoCheio, BigDecimal valor) {
        return precoCheio.multiply(valor).divide(CEM, 2, RoundingMode.HALF_UP);
    }
}
