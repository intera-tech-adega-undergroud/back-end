package com.intera.adegaunderground.service;

import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.repository.EventoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CreditValidationTest {
    private EventoService service;
    private ClienteRepository clients;
    private EventoRepository events;

    @BeforeEach
    void setUp() {
        service = new EventoService(mock(EstoqueNotifier.class));
        // D-Q / item 15: sem promoção vigente (mapa vazio) e composição do combo simulada.
        org.springframework.test.util.ReflectionTestUtils.setField(service, "promocaoAplicador",
                mock(PromocaoAplicador.class));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "eventoComboItemRepository",
                mock(com.intera.adegaunderground.repository.EventoComboItemRepository.class));
        clients = mock(ClienteRepository.class);
        events = mock(EventoRepository.class);
        ReflectionTestUtils.setField(service, "clienteRepository", clients);
        ReflectionTestUtils.setField(service, "eventoRepository", events);
    }

    @Test
    void periodUsesFilteredQueryInsteadOfAllClients() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = start.plusDays(2);
        when(events.buscarTodosClientesFiadoPorPeriodo(start, end)).thenReturn(List.of());
        assertTrue(service.buscarFiadosPorPeriodo(start, end).isEmpty());
        verify(events).buscarTodosClientesFiadoPorPeriodo(start, end);
        verifyNoInteractions(clients);
    }

    @Test
    void invalidPeriodsAreRejected() {
        LocalDate day = LocalDate.of(2026, 1, 1);
        assertThrows(IllegalArgumentException.class, () -> service.buscarFiadosPorPeriodo(day, null));
        assertThrows(IllegalArgumentException.class, () -> service.buscarFiadosPorPeriodo(day, day.minusDays(1)));
    }

    // O pagamento de fiado saiu do EventoService (D-T): testes em FiadoPaymentTest.
}
