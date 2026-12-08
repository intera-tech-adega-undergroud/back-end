package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.HistoricoPrecoDTO;
import com.intera.adegaunderground.entity.OrigemPreco;
import com.intera.adegaunderground.repository.HistoricoPrecoRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/** Histórico de preços (D-K): período padrão de 90 dias, validação do período e produto inexistente. */
class PriceHistoryTest {
    private HistoricoPrecoRepository history;
    private ProdutoRepository products;
    private HistoricoPrecoService service;

    @BeforeEach
    void setUp() {
        history = mock(HistoricoPrecoRepository.class);
        products = mock(ProdutoRepository.class);
        ZoneId zone = ZoneId.of("America/Sao_Paulo");
        // 05/12/2026 às 10h em São Paulo.
        Clock clock = Clock.fixed(LocalDateTime.of(2026, 12, 5, 10, 0).atZone(zone).toInstant(), zone);
        service = new HistoricoPrecoService(history, products, clock);
        when(products.existsById(7)).thenReturn(true);
    }

    @Test
    void withoutDatesTheLast90DaysIncludingTodayAreQueried() {
        service.listar(7, null, null);

        // 07/09 a 05/12 = 90 dias do calendário; o fim é exclusivo (início do dia seguinte).
        verify(history).doProduto(7, LocalDateTime.of(2026, 9, 7, 0, 0), LocalDateTime.of(2026, 12, 6, 0, 0));
    }

    @Test
    void explicitPeriodIncludesBothEnds() {
        service.listar(7, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

        verify(history).doProduto(7, LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 2, 1, 0, 0));
    }

    @Test
    void theRepositoryOrderAndFieldsAreReturnedAsIs() {
        HistoricoPrecoDTO recent = new HistoricoPrecoDTO(new BigDecimal("10.00"), new BigDecimal("12.00"), 2,
                "Junior", LocalDateTime.of(2026, 12, 4, 18, 0), OrigemPreco.APLICACAO);
        HistoricoPrecoDTO initial = new HistoricoPrecoDTO(null, new BigDecimal("10.00"), null, null,
                LocalDateTime.of(2026, 11, 1, 9, 0), OrigemPreco.INICIAL);
        when(history.doProduto(anyInt(), any(), any())).thenReturn(List.of(recent, initial));

        assertEquals(List.of(recent, initial), service.listar(7, null, null));
    }

    @Test
    void invalidPeriodsAreRejectedBeforeQuerying() {
        LocalDate d = LocalDate.of(2026, 12, 3);
        assertThrows(IllegalArgumentException.class, () -> service.listar(7, d, null));
        assertThrows(IllegalArgumentException.class, () -> service.listar(7, null, d));
        assertThrows(IllegalArgumentException.class, () -> service.listar(7, d, d.minusDays(1)));
        assertThrows(IllegalArgumentException.class, () -> service.listar(7, d, LocalDate.MAX));
        verifyNoInteractions(history);
    }

    @Test
    void unknownProductIsNotFound() {
        when(products.existsById(99)).thenReturn(false);

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.listar(99, null, null));
        assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode());
        verifyNoInteractions(history);
    }

    @Test
    void singleDayPeriodIsAllowed() {
        LocalDate d = LocalDate.of(2026, 12, 3);
        service.listar(7, d, d);

        verify(history).doProduto(7, LocalDateTime.of(2026, 12, 3, 0, 0), LocalDateTime.of(2026, 12, 4, 0, 0));
    }
}
