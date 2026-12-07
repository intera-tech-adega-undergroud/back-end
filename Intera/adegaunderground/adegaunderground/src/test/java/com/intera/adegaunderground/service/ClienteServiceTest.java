package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.repository.EventoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Exclusão de cliente: 409 com saldo ou histórico, nunca FK estourando em 500. */
class ClienteServiceTest {
    private ClienteRepository clients;
    private EventoRepository events;
    private ClienteService service;

    @BeforeEach
    void setUp() {
        clients = mock(ClienteRepository.class);
        events = mock(EventoRepository.class);
        service = new ClienteService(clients, events);
    }

    private Cliente client(int id, String debt) {
        Cliente c = new Cliente();
        c.setIdCliente(id);
        c.setSaldoDevedor(new BigDecimal(debt));
        when(clients.findParaMovimentar(id)).thenReturn(Optional.of(c));
        return c;
    }

    @Test
    void customerWithDebtIsNotDeleted() {
        client(1, "10.00");
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.excluir(1));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains("saldo devedor"));
        verify(clients, never()).delete(any());
    }

    @Test
    void negativeBalanceAlsoBlocks() {
        client(1, "-0.01");
        assertThrows(ResponseStatusException.class, () -> service.excluir(1));
        verify(clients, never()).delete(any());
    }

    @Test
    void customerWithHistoryIsNotDeleted() {
        client(2, "0.00");
        when(events.existsByCliente_IdCliente(2)).thenReturn(true);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.excluir(2));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains("histórico"));
        verify(clients, never()).delete(any());
    }

    @Test
    void customerWithoutDebtNorHistoryIsDeleted() {
        Cliente c = client(3, "0");
        assertTrue(service.excluir(3));
        verify(clients).delete(c);
    }

    @Test
    void unknownCustomerReturnsFalse() {
        when(clients.findParaMovimentar(9)).thenReturn(Optional.empty());
        assertFalse(service.excluir(9));
        verify(clients, never()).delete(any());
    }
}
