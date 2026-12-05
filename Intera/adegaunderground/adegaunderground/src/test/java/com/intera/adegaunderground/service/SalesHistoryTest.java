package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.VendaHistoricoDTO;
import com.intera.adegaunderground.entity.Evento;
import com.intera.adegaunderground.entity.EventoPagamento;
import com.intera.adegaunderground.entity.FormaPagamento;
import com.intera.adegaunderground.entity.StatusVenda;
import com.intera.adegaunderground.pagination.CursorCodec;
import com.intera.adegaunderground.repository.CursorQueryRepository;
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.EventoRepository;
import com.intera.adegaunderground.repository.ItemEventoRepository;
import com.intera.adegaunderground.repository.VendaHistoricoLinha;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * Histórico paginado de vendas. A consulta ao banco é simulada: aqui se verifica o que o serviço manda para
 * ela (filtros combinados, período, cursor) e como monta cada linha. A JPQL em si é compilada contra o
 * mapeamento em SalesHistoryQueryTest.
 */
class SalesHistoryTest {
    private CursorQueryRepository queries;
    private EventoPagamentoRepository payments;
    private VendaConsultaService service;

    @BeforeEach
    void setUp() {
        queries = mock(CursorQueryRepository.class);
        payments = mock(EventoPagamentoRepository.class);
        service = new VendaConsultaService(mock(EventoRepository.class), mock(ItemEventoRepository.class),
                payments, queries);
        when(payments.findDivisaoDasVendas(any())).thenReturn(List.of());
    }

    private static VendaHistoricoLinha row(int id, StatusVenda status, String total, String legacyPayment) {
        return new VendaHistoricoLinha(id, LocalDateTime.of(2026, 12, 3, 20, 0).plusMinutes(id), status,
                4, "João Victor", 5, new BigDecimal(total), BigDecimal.ZERO, legacyPayment, false);
    }

    private static EventoPagamento payment(int idSale, String description) {
        Evento sale = new Evento();
        sale.setIdEvento(idSale);
        FormaPagamento form = new FormaPagamento();
        form.setDescricao(description);
        EventoPagamento p = new EventoPagamento();
        p.setEvento(sale);
        p.setFormaPagamento(form);
        return p;
    }

    private static String scope(Integer idVenda, LocalDate start, LocalDate end, Integer seller, Integer register) {
        return CursorCodec.scope("sales|" + idVenda + "|" + start + "|" + end + "|" + seller + "|" + register);
    }

    @Test
    void combinedFiltersGoTogetherToTheQueryAndThePeriodIncludesTheWholeLastDay() {
        LocalDate start = LocalDate.of(2026, 12, 1);
        LocalDate end = LocalDate.of(2026, 12, 3);

        service.listarHistorico(null, 20, 42, start, end, 4, 5);

        verify(queries).findSalesBefore(0, 20, 42, LocalDateTime.of(2026, 12, 1, 0, 0),
                LocalDateTime.of(2026, 12, 4, 0, 0), 4, 5);
    }

    @Test
    void absentFiltersAreSentAsNullAndEachDateCanBeUsedAlone() {
        service.listarHistorico(null, 20, null, null, null, null, null);
        service.listarHistorico(null, 20, null, LocalDate.of(2026, 12, 1), null, null, null);
        service.listarHistorico(null, 20, null, null, LocalDate.of(2026, 12, 3), null, 5);

        verify(queries).findSalesBefore(0, 20, null, null, null, null, null);
        verify(queries).findSalesBefore(0, 20, null, LocalDateTime.of(2026, 12, 1, 0, 0), null, null, null);
        verify(queries).findSalesBefore(0, 20, null, null, LocalDateTime.of(2026, 12, 4, 0, 0), null, 5);
    }

    @Test
    void paginationReturnsTheLimitAndACursorThatContinuesBeforeTheLastSale() {
        when(queries.findSalesBefore(eq(0), anyInt(), any(), any(), any(), any(), any())).thenReturn(List.of(
                row(30, StatusVenda.CONCLUIDA, "10.00", null),
                row(29, StatusVenda.CONCLUIDA, "20.00", null),
                row(27, StatusVenda.CONCLUIDA, "30.00", null)));

        CursorPage<VendaHistoricoDTO> first = service.listarHistorico(null, 2, null, null, null, 4, null);

        assertEquals(List.of(30, 29), first.content().stream().map(VendaHistoricoDTO::id).toList());
        assertTrue(first.hasNext());
        assertEquals(29, CursorCodec.decode(first.nextCursor(), scope(null, null, null, 4, null)));
        // A divisão do pagamento é buscada só para as linhas da página, não para a linha extra.
        verify(payments).findDivisaoDasVendas(List.of(30, 29));

        when(queries.findSalesBefore(eq(29), anyInt(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(row(27, StatusVenda.CONCLUIDA, "30.00", null)));

        CursorPage<VendaHistoricoDTO> second = service.listarHistorico(first.nextCursor(), 2, null, null, null, 4, null);

        assertEquals(List.of(27), second.content().stream().map(VendaHistoricoDTO::id).toList());
        assertFalse(second.hasNext());
        assertNull(second.nextCursor());
    }

    @Test
    void aCursorOnlyWorksWithTheFiltersItWasCreatedFor() {
        String cursor = CursorCodec.encode(scope(null, null, null, 4, null), 29);

        assertThrows(IllegalArgumentException.class,
                () -> service.listarHistorico(cursor, 2, null, null, null, 7, null));
        verify(queries, never()).findSalesBefore(anyInt(), anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    void eachRowUsesTheValuesRecordedOnTheSaleAndSummarizesTheSplitPayment() {
        when(queries.findSalesBefore(anyInt(), anyInt(), any(), any(), any(), any(), any())).thenReturn(List.of(
                row(31, StatusVenda.CONCLUIDA, "57.50", "DINHEIRO")));
        when(payments.findDivisaoDasVendas(List.of(31))).thenReturn(List.of(
                payment(31, "Dinheiro"), payment(31, "Pix"), payment(31, "Dinheiro")));

        VendaHistoricoDTO sale = service.listarHistorico(null, 20, null, null, null, null, null).content().get(0);

        assertEquals(31, sale.id());
        assertEquals("CONCLUIDA", sale.status());
        assertEquals(4, sale.idResponsavel());
        assertEquals("João Victor", sale.responsavel());
        assertEquals(5, sale.idCaixa());
        assertEquals(new BigDecimal("57.50"), sale.total());
        assertEquals("Dinheiro + Pix", sale.formaPagamento());
    }

    @Test
    void eachRowCarriesTheDiscountRecordedOnTheSale() {
        VendaHistoricoLinha discounted = new VendaHistoricoLinha(35, LocalDateTime.of(2026, 12, 3, 21, 0),
                StatusVenda.CONCLUIDA, 4, "João Victor", 5, new BigDecimal("45.00"), new BigDecimal("5.00"),
                null, false);
        when(queries.findSalesBefore(anyInt(), anyInt(), any(), any(), any(), any(), any())).thenReturn(List.of(
                discounted, row(34, StatusVenda.CONCLUIDA, "20.00", null)));

        List<VendaHistoricoDTO> rows = service.listarHistorico(null, 20, null, null, null, null, null).content();

        assertEquals(new BigDecimal("5.00"), rows.get(0).descontoValor());
        assertEquals(new BigDecimal("45.00"), rows.get(0).total());
        assertEquals(BigDecimal.ZERO, rows.get(1).descontoValor());
    }

    @Test
    void cancelledSalesAreListedAndIdentifiedByTheStatus() {
        when(queries.findSalesBefore(anyInt(), anyInt(), any(), any(), any(), any(), any())).thenReturn(List.of(
                row(33, StatusVenda.CANCELADA, "15.00", null),
                row(32, StatusVenda.CONCLUIDA, "8.00", null)));

        List<VendaHistoricoDTO> rows = service.listarHistorico(null, 20, null, null, null, null, null).content();

        assertEquals(List.of("CANCELADA", "CONCLUIDA"), rows.stream().map(VendaHistoricoDTO::status).toList());
        assertEquals(new BigDecimal("15.00"), rows.get(0).total());
    }

    @Test
    void legacySaleWithoutRecordedPaymentsShowsTheOldPaymentText() {
        VendaHistoricoLinha legacy = new VendaHistoricoLinha(3, LocalDateTime.of(2025, 5, 1, 18, 0),
                StatusVenda.CONCLUIDA, 2, "Antigo", null, new BigDecimal("12.00"), BigDecimal.ZERO, "Cartão", true);
        VendaHistoricoLinha legacyWithoutText = new VendaHistoricoLinha(2, LocalDateTime.of(2025, 5, 1, 17, 0),
                StatusVenda.CONCLUIDA, 2, "Antigo", null, new BigDecimal("9.00"), BigDecimal.ZERO, null, true);
        when(queries.findSalesBefore(anyInt(), anyInt(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(legacy, legacyWithoutText));

        List<VendaHistoricoDTO> rows = service.listarHistorico(null, 20, null, null, null, null, null).content();

        assertEquals("Cartão", rows.get(0).formaPagamento());
        assertNull(rows.get(1).formaPagamento());
        assertNull(rows.get(0).idCaixa());
        assertTrue(rows.get(0).valoresEstimados());
    }

    @Test
    void emptyResultDoesNotQueryPayments() {
        CursorPage<VendaHistoricoDTO> page = service.listarHistorico(null, 20, 999, null, null, null, null);

        assertTrue(page.content().isEmpty());
        assertFalse(page.hasNext());
        verify(payments, never()).findDivisaoDasVendas(any());
    }

    @Test
    void invalidParametersAreRejectedBeforeQuerying() {
        LocalDate d = LocalDate.of(2026, 12, 3);
        assertThrows(IllegalArgumentException.class, () -> service.listarHistorico(null, 0, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.listarHistorico(null, 101, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.listarHistorico(null, 20, null, d, d.minusDays(1), null, null));
        assertThrows(IllegalArgumentException.class, () -> service.listarHistorico(null, 20, 0, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.listarHistorico(null, 20, null, null, null, -1, null));
        assertThrows(IllegalArgumentException.class, () -> service.listarHistorico(null, 20, null, null, null, null, 0));
        assertThrows(IllegalArgumentException.class, () -> service.listarHistorico(null, 20, null, null, LocalDate.MAX, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.listarHistorico("lixo", 20, null, null, null, null, null));
        verify(queries, never()).findSalesBefore(anyInt(), anyInt(), any(), any(), any(), any(), any());
    }
}
