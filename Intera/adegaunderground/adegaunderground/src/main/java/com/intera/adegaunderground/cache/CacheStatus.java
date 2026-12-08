package com.intera.adegaunderground.cache;

/** Resultado do acesso ao cache, devolvido no header {@value #HEADER} dos endpoints cacheados. */
public enum CacheStatus {
    /** Valor lido do cache. */
    HIT,
    /** Não estava no cache (ou estava ilegível): calculado no banco e gravado. */
    MISS,
    /** Cache desligado ou Redis indisponível: calculado no banco, sem cache. */
    BYPASS;

    public static final String HEADER = "X-Cache";
}
