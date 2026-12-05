package com.intera.adegaunderground.service;

import java.math.BigDecimal;

/**
 * Strategy do benefício da promoção (D-Q = 1). Cada {@code tipo_beneficio} tem uma implementação; a venda só
 * conhece esta interface, então um tipo novo não mexe na venda (só uma classe nova e o CHECK do banco).
 */
public interface BeneficioPromocao {

    /** Código gravado em promocao.tipo_beneficio (ex.: PERCENTUAL). */
    String tipo();

    /** Valida o {@code valor} da promoção para este tipo; lança IllegalArgumentException (400). */
    void validarValor(BigDecimal valor);

    /**
     * Desconto por UNIDADE sobre o preço cheio, já em 2 casas. Pode passar do preço: o teto (preço final ≥ 0) é
     * aplicado por quem chama, igual para todos os tipos.
     */
    BigDecimal descontoPorUnidade(BigDecimal precoCheio, BigDecimal valor);
}
