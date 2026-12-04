package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.repository.ClienteRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** D-F, opção 1: o fiado só é abatido se o saldo devedor atual cobrir o valor (a dívida é um valor único). */
class SaldoDevedorServiceTest {
    private EntityManager em;
    private ClienteRepository clients;
    private SaldoDevedorService service;

    @BeforeEach
    void setUp() {
        em = mock(EntityManager.class);
        clients = mock(ClienteRepository.class);
        when(clients.save(any(Cliente.class))).thenAnswer(i -> i.getArgument(0));
        service = new SaldoDevedorService(em, clients);
    }

    private Cliente customer(String debt) {
        Cliente c = new Cliente();
        c.setIdCliente(2);
        c.setSaldoDevedor(debt == null ? null : new BigDecimal(debt));
        when(em.find(Cliente.class, 2, LockModeType.PESSIMISTIC_WRITE)).thenReturn(c);
        return c;
    }

    @Test
    void lowersTheDebtByTheExactValueUnderALock() {
        Cliente c = customer("75.50");

        service.abater(2, new BigDecimal("25.5"), "cancelar esta venda");

        assertEquals(new BigDecimal("50.00"), c.getSaldoDevedor());
        verify(em).find(Cliente.class, 2, LockModeType.PESSIMISTIC_WRITE);
        verify(clients).save(c);
    }

    @Test
    void debtEqualToTheValueGoesToZero() {
        Cliente c = customer("40.00");

        service.abater(2, new BigDecimal("40"), "cancelar esta venda");

        assertEquals(new BigDecimal("0.00"), c.getSaldoDevedor());
    }

    @Test
    void smallerDebtIsRejectedWithAClearMessageAndNothingChanges() {
        Cliente c = customer("39.99");

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.abater(2, new BigDecimal("40"), "cancelar esta venda"));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals("Não é possível cancelar esta venda: o saldo devedor do cliente (R$ 39.99) é menor que o fiado"
                + " a abater (R$ 40.00). Parte desse fiado já foi paga.", e.getReason());
        assertEquals(new BigDecimal("39.99"), c.getSaldoDevedor());
        verify(clients, never()).save(any());
    }

    @Test
    void missingDebtCountsAsZero() {
        customer(null);

        assertThrows(ResponseStatusException.class, () -> service.abater(2, BigDecimal.ONE, "reembolsar em fiado"));
    }
}
