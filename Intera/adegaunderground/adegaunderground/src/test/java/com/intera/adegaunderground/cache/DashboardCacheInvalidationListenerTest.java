package com.intera.adegaunderground.cache;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DashboardCacheInvalidationListenerTest {

    @Test
    void limpaOsTresCaches() {
        DashboardCache cache = mock(DashboardCache.class);

        new DashboardCacheInvalidationListener(cache)
                .aoAlterarDados(new DashboardDadosAlteradosEvent(DashboardDadosAlteradosEvent.VENDA_REGISTRADA));

        verify(cache).limpar("resumo");
        verify(cache).limpar("mais-vendidos");
        verify(cache).limpar("ranking-vendedores");
        verifyNoMoreInteractions(cache);
    }

    @Test
    void engoleFalhaEContinuaComOsOutrosCaches() {
        DashboardCache cache = mock(DashboardCache.class);
        doThrow(new RedisConnectionFailureException("fora do ar")).when(cache).limpar("resumo");
        doThrow(new IllegalStateException("inesperado")).when(cache).limpar("mais-vendidos");

        assertDoesNotThrow(() -> new DashboardCacheInvalidationListener(cache)
                .aoAlterarDados(new DashboardDadosAlteradosEvent(DashboardDadosAlteradosEvent.CAIXA_FECHADO)));

        verify(cache).limpar("ranking-vendedores");
    }

    @Test
    void rodaSoDepoisDoCommit() throws NoSuchMethodException {
        TransactionalEventListener anotacao = DashboardCacheInvalidationListener.class
                .getMethod("aoAlterarDados", DashboardDadosAlteradosEvent.class)
                .getAnnotation(TransactionalEventListener.class);
        assertEquals(TransactionPhase.AFTER_COMMIT, anotacao.phase());
        assertTrue(anotacao.fallbackExecution());
    }
}
