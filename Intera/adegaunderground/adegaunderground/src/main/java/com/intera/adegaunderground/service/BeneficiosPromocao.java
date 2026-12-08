package com.intera.adegaunderground.service;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Registro das estratégias de benefício, por tipo (as implementações de BeneficioPromocao do contexto). */
@Component
public class BeneficiosPromocao {

    private final Map<String, BeneficioPromocao> porTipo = new TreeMap<>();

    public BeneficiosPromocao(List<BeneficioPromocao> estrategias) {
        for (BeneficioPromocao b : estrategias) {
            if (porTipo.put(b.tipo(), b) != null) {
                throw new IllegalStateException("Dois benefícios de promoção com o tipo " + b.tipo());
            }
        }
    }

    /** Estratégia do tipo (sem diferenciar maiúsculas); tipo desconhecido → IllegalArgumentException (400). */
    public BeneficioPromocao de(String tipo) {
        BeneficioPromocao b = tipo == null ? null : porTipo.get(tipo.trim().toUpperCase(Locale.ROOT));
        if (b == null) {
            throw new IllegalArgumentException("Tipo de benefício inválido: " + tipo + ". Use " + porTipo.keySet() + ".");
        }
        return b;
    }

    public Set<String> tipos() {
        return porTipo.keySet();
    }
}
