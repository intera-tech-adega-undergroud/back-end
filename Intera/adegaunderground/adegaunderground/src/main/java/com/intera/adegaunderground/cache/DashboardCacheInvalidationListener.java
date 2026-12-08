package com.intera.adegaunderground.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Limpa os 3 caches do dashboard depois do commit (mesmo padrão AFTER_COMMIT da D2): transação desfeita não limpa
 * nada. Falha do Redis só gera WARN (o TTL limita a defasagem) e nunca chega à transação nem à resposta da venda.
 */
@Component
public class DashboardCacheInvalidationListener {

    private static final Logger logger = LoggerFactory.getLogger(DashboardCacheInvalidationListener.class);

    private final DashboardCache cache;

    public DashboardCacheInvalidationListener(DashboardCache cache) {
        this.cache = cache;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void aoAlterarDados(DashboardDadosAlteradosEvent evento) {
        String origem = evento == null ? null : evento.origem();
        for (String nome : DashboardCache.CACHES) {
            try {
                cache.limpar(nome);
            } catch (RuntimeException e) {
                logger.warn("cache_invalidacao_falhou cache={} origem={} erro={} mensagem={}",
                        nome, origem, e.getClass().getSimpleName(), e.getMessage());
            }
        }
    }
}
