package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.ExtratoFiadoDTO;
import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.entity.StatusVenda;
import com.intera.adegaunderground.entity.TipoEvento;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.repository.ExtratoDevolucaoLinha;
import com.intera.adegaunderground.repository.ExtratoEventoLinha;
import com.intera.adegaunderground.repository.ExtratoFiadoQueryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/** D-U: extrato de fiado do cliente com saldo corrido. */
class FiadoStatementTest {
    private ClienteRepository clients;
    private ExtratoFiadoQueryRepository queries;
    private ExtratoFiadoService service;
    private Cliente client;

    @BeforeEach
    void setUp() {
        clients = mock(ClienteRepository.class);
        queries = mock(ExtratoFiadoQueryRepository.class);
        service = new ExtratoFiadoService(clients, queries);
        client = new Cliente();
        client.setIdCliente(1);
        client.setNome("Carlos");
        client.setSaldoDevedor(new BigDecimal("60.00"));
        when(clients.findById(1)).thenReturn(Optional.of(client));
    }

    private static LocalDateTime at(int day, int hour) {
        return LocalDateTime.of(2026, 12, day, hour, 0);
    }

    private static ExtratoEventoLinha sale(int id, LocalDateTime when, StatusVenda status, String total, String fiado,
                                           long payments, boolean paid) {
        return new ExtratoEventoLinha(id, TipoEvento.VENDA, status, when, new BigDecimal(total), paid,
                "DINHEIRO + FIADO", null, 7, 4, "João Victor",
                status == StatusVenda.CANCELADA ? when.plusHours(1) : null,
                status == StatusVenda.CANCELADA ? "desistiu" : null, new BigDecimal(fiado), payments);
    }

    private static ExtratoEventoLinha receipt(int id, LocalDateTime when, StatusVenda status, String value) {
        return new ExtratoEventoLinha(id, TipoEvento.RECEBIMENTO, status, when, new BigDecimal(value), true, "Pix",
                "pagou parte", 7, 4, "João Victor", null, null, BigDecimal.ZERO, 1L);
    }

    @Test
    void linesComeNewestFirstWithARunningBalanceThatEndsInTheCurrentDebt() {
        // Linha do tempo: venda fiado 100 (dia 1), venda cancelada (dia 2), recebimento 30 (dia 3),
        // recebimento estornado (dia 4), devolução em fiado 10 (dia 5). Saldo atual 60.
        when(queries.eventos(1, null)).thenReturn(List.of(
                receipt(14, at(4, 10), StatusVenda.CANCELADA, "25.00"),
                receipt(13, at(3, 10), StatusVenda.CONCLUIDA, "30.00"),
                sale(12, at(2, 10), StatusVenda.CANCELADA, "50.00", "50.00", 1, false),
                sale(11, at(1, 10), StatusVenda.CONCLUIDA, "120.00", "100.00", 2, false),
                sale(10, at(1, 9), StatusVenda.CONCLUIDA, "40.00", "0", 1, true)));   // venda à vista: fora
        when(queries.devolucoesEmFiado(1, null)).thenReturn(List.of(
                new ExtratoDevolucaoLinha(3, 11, at(5, 10), new BigDecimal("10.00"), 7, 4, "João Victor", "quebrada")));

        ExtratoFiadoDTO dto = service.extrato(1, null, null);

        assertEquals(1, dto.idCliente());
        assertEquals("Carlos", dto.cliente());
        assertEquals(new BigDecimal("60.00"), dto.saldoAtual());
        List<ExtratoFiadoDTO.Linha> l = dto.linhas();
        assertEquals(List.of("DEVOLUCAO", "RECEBIMENTO", "RECEBIMENTO", "VENDA", "VENDA"),
                l.stream().map(ExtratoFiadoDTO.Linha::tipo).toList());
        assertEquals(List.of("60.00", "70.00", "70.00", "100.00", "100.00"),
                l.stream().map(x -> x.saldoApos().setScale(2).toPlainString()).toList());
        assertEquals(List.of("-10.00", "0", "-30.00", "0", "100.00"),
                l.stream().map(x -> x.efeito().toPlainString()).toList());
        assertEquals(0, BigDecimal.ZERO.compareTo(dto.saldoInicioPeriodo()));

        ExtratoFiadoDTO.Linha devolucao = l.get(0);
        assertEquals(3, devolucao.idDevolucao());
        assertEquals(11, devolucao.idEvento());
        assertEquals("quebrada", devolucao.descricao());
        ExtratoFiadoDTO.Linha estornado = l.get(1);
        assertEquals("CANCELADA", estornado.status());
        assertEquals(new BigDecimal("25.00"), estornado.valor());
        ExtratoFiadoDTO.Linha venda = l.get(4);
        assertEquals(new BigDecimal("100.00"), venda.valor());   // só a parte fiado
        assertEquals(4, venda.funcionario().id());
        assertEquals("CANCELADA", l.get(3).status());
        assertEquals("desistiu", l.get(3).motivoCancelamento());
    }

    @Test
    void oldSalesWithoutPaymentSplitUseTheTotalWhenUnpaid() {
        when(queries.eventos(1, null)).thenReturn(List.of(
                sale(21, at(2, 10), StatusVenda.CONCLUIDA, "35.00", "0", 0, false),
                sale(20, at(1, 10), StatusVenda.CONCLUIDA, "15.00", "0", 0, true)));
        when(queries.devolucoesEmFiado(1, null)).thenReturn(List.of());

        ExtratoFiadoDTO dto = service.extrato(1, null, null);

        assertEquals(1, dto.linhas().size());
        assertEquals(new BigDecimal("35.00"), dto.linhas().get(0).valor());
        // O saldo antes do histórico listado fecha com o saldo atual (60 - 35 = 25 de saldo antigo).
        assertEquals(0, new BigDecimal("25.00").compareTo(dto.saldoInicioPeriodo()));
    }

    @Test
    void thePeriodHidesLaterLinesButKeepsThemInTheRunningBalance() {
        LocalDateTime start = LocalDate.of(2026, 12, 2).atStartOfDay();
        when(queries.eventos(1, start)).thenReturn(List.of(
                receipt(31, at(4, 10), StatusVenda.CONCLUIDA, "20.00"),   // depois do período
                sale(30, at(2, 10), StatusVenda.CONCLUIDA, "50.00", "50.00", 1, false)));
        when(queries.devolucoesEmFiado(1, start)).thenReturn(List.of());

        ExtratoFiadoDTO dto = service.extrato(1, LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 3));

        assertEquals(1, dto.linhas().size());
        assertEquals(30, dto.linhas().get(0).idEvento());
        assertEquals(0, new BigDecimal("80.00").compareTo(dto.linhas().get(0).saldoApos()));
        assertEquals(0, new BigDecimal("30.00").compareTo(dto.saldoInicioPeriodo()));
        assertEquals(LocalDate.of(2026, 12, 2), dto.dataInicio());
    }

    @Test
    void errors() {
        when(clients.findById(99)).thenReturn(Optional.empty());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> service.extrato(99, null, null)).getStatusCode());
        assertThrows(IllegalArgumentException.class,
                () -> service.extrato(1, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 1)));
        assertThrows(IllegalArgumentException.class, () -> service.extrato(1, null, LocalDate.MAX));
        verify(queries, never()).eventos(any(), any());
    }

    @Test
    void withoutMovementsTheStatementIsEmptyAndStartsAtTheCurrentDebt() {
        when(queries.eventos(eq1(), isNull())).thenReturn(List.of());
        when(queries.devolucoesEmFiado(eq1(), isNull())).thenReturn(List.of());

        ExtratoFiadoDTO dto = service.extrato(1, null, null);

        assertTrue(dto.linhas().isEmpty());
        assertEquals(0, new BigDecimal("60.00").compareTo(dto.saldoInicioPeriodo()));
    }

    private static Integer eq1() {
        return org.mockito.ArgumentMatchers.eq(1);
    }
}
