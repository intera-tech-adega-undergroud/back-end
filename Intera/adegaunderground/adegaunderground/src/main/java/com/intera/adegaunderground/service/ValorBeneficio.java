package com.intera.adegaunderground.service;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** VALOR: desconto fixo em R$ por unidade (valor > 0). */
@Component
public class ValorBeneficio implements BeneficioPromocao {

    public static final String TIPO = "VALOR";

    @Override
    public String tipo() {
        return TIPO;
    }

    @Override
    public void validarValor(BigDecimal valor) {
        if (valor == null || valor.signum() <= 0) {
            throw new IllegalArgumentException("Promoção por valor: o desconto por unidade deve ser maior que 0.");
        }
    }

    @Override
    public BigDecimal descontoPorUnidade(BigDecimal precoCheio, BigDecimal valor) {
        return valor.setScale(2, RoundingMode.HALF_UP);
    }
}
