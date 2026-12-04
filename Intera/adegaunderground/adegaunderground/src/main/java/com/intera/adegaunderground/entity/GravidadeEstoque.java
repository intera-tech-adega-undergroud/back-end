package com.intera.adegaunderground.entity;

/**
 * Gravidade da falta de estoque, a mesma do alerta em tempo real (CLAUDE.md; calculada também no Notification
 * Service): saldo &lt; 0 → CRITICAL, saldo = 0 → HIGH, 0 &lt; saldo ≤ mínimo → MEDIUM.
 */
public enum GravidadeEstoque {
    CRITICAL("Estoque negativo, provável entrada não registrada"),
    HIGH("Estoque zerado"),
    MEDIUM("Estoque abaixo do mínimo");

    private final String mensagem;

    GravidadeEstoque(String mensagem) {
        this.mensagem = mensagem;
    }

    public String getMensagem() {
        return mensagem;
    }

    /** Gravidade do saldo, ou {@code null} quando não precisa de reposição (saldo acima do mínimo). */
    public static GravidadeEstoque classificar(int saldo, int minimo) {
        if (saldo < 0) return CRITICAL;
        if (saldo == 0) return HIGH;
        if (saldo <= minimo) return MEDIUM;
        return null;
    }
}
