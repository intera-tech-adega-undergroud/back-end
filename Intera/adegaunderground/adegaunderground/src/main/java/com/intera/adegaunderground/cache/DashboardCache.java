package com.intera.adegaunderground.cache;

import java.util.List;
import java.util.function.Supplier;

/**
 * Porta do cache do dashboard (cache-aside). O DashboardService só conhece esta interface; o Redis fica no adapter
 * {@link RedisDashboardCache}. Contrato: nunca lança exceção por falha do cache (fail-open); só as exceções do próprio
 * {@code calcular} (banco) sobem para quem chamou.
 */
public interface DashboardCache {

    String RESUMO = "resumo";
    String MAIS_VENDIDOS = "mais-vendidos";
    String RANKING_VENDEDORES = "ranking-vendedores";

    /** Os caches limpos quando os números do dashboard mudam. /reposicao não é cacheado. */
    List<String> CACHES = List.of(RESUMO, MAIS_VENDIDOS, RANKING_VENDEDORES);

    /** Cache desligado: sempre calcula (usado nos testes antigos do DashboardService). */
    DashboardCache DESLIGADO = new DashboardCache() {
        @Override
        public <T> T obterOuCalcular(String cache, String chave, Class<T> tipo, Supplier<T> calcular) {
            return calcular.get();
        }

        @Override
        public void limpar(String cache) {
        }
    };

    /**
     * Devolve o valor guardado em {@code cache}/{@code chave} (HIT) ou calcula, grava com o TTL e devolve (MISS).
     * Cache desligado ou indisponível: calcula direto (BYPASS).
     */
    <T> T obterOuCalcular(String cache, String chave, Class<T> tipo, Supplier<T> calcular);

    /** Remove todas as chaves de um cache (sem tocar nas demais chaves do Redis). Pode lançar em falha do Redis. */
    void limpar(String cache);
}
