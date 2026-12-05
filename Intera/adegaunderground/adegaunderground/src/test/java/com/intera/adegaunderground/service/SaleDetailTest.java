package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.VendaDetalheDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.repository.CursorQueryRepository;
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.EventoRepository;
import com.intera.adegaunderground.repository.ItemEventoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Detalhamento da venda com a divisão do pagamento. */
class SaleDetailTest {
    private EventoRepository events;
    private ItemEventoRepository items;
    private EventoPagamentoRepository payments;
    private VendaConsultaService service;

    @BeforeEach
    void setUp() {
        events = mock(EventoRepository.class);
        items = mock(ItemEventoRepository.class);
        payments = mock(EventoPagamentoRepository.class);
        service = new VendaConsultaService(events, items, payments, mock(CursorQueryRepository.class));
    }

    private Evento sale(int id, TipoEvento type) {
        Funcionario seller = new Funcionario();
        seller.setIdFuncionario(4);
        seller.setNomeUsuario("João Victor");
        Evento e = new Evento();
        e.setIdEvento(id);
        e.setTipo(type);
        e.setFuncionario(seller);
        e.setFormaPagamento("DINHEIRO + PIX");
        e.setTotal(new BigDecimal("50.00"));
        when(events.findById((long) id)).thenReturn(Optional.of(e));
        return e;
    }

    private EventoPagamento payment(String code, String received, String applied, String change) {
        FormaPagamento f = new FormaPagamento();
        f.setCodigo(code);
        f.setDescricao(code);
        EventoPagamento p = new EventoPagamento();
        p.setFormaPagamento(f);
        p.setValorRecebido(new BigDecimal(received));
        p.setValorAplicado(new BigDecimal(applied));
        p.setTroco(new BigDecimal(change));
        return p;
    }

    @Test
    void detailShowsEachPartOfASplitPaymentWithChange() {
        sale(10, TipoEvento.VENDA);
        when(items.findItensDaVenda(10)).thenReturn(List.of());
        when(payments.findDivisaoDaVenda(10)).thenReturn(List.of(
                payment("DINHEIRO", "40.00", "30.00", "10.00"),
                payment("PIX", "20.00", "20.00", "0.00")));

        VendaDetalheDTO detail = service.detalhar(10);

        assertEquals(2, detail.pagamentos().size());
        assertEquals("DINHEIRO", detail.pagamentos().get(0).forma());
        assertEquals(new BigDecimal("30.00"), detail.pagamentos().get(0).valorAplicado());
        assertEquals(new BigDecimal("10.00"), detail.pagamentos().get(0).troco());
        assertEquals("PIX", detail.pagamentos().get(1).forma());
        assertEquals("João Victor", detail.responsavel());
        assertEquals(new BigDecimal("50.00"), detail.total());
    }

    @Test
    void legacySaleWithoutRecordedSplitReturnsAnEmptyList() {
        sale(11, TipoEvento.VENDA);
        when(items.findItensDaVenda(11)).thenReturn(List.of());
        when(payments.findDivisaoDaVenda(11)).thenReturn(List.of());

        VendaDetalheDTO detail = service.detalhar(11);

        assertTrue(detail.pagamentos().isEmpty());
        assertEquals("DINHEIRO + PIX", detail.formaPagamento());
    }

    @Test
    void detailShowsWhoGrantedTheDiscount() {
        Evento e = sale(13, TipoEvento.VENDA);
        Funcionario manager = new Funcionario();
        manager.setIdFuncionario(2);
        manager.setNomeUsuario("Junior");
        e.setSubtotal(new BigDecimal("55.00"));
        e.setDescontoTipo(DescontoTipo.VALOR);
        e.setDescontoValor(new BigDecimal("5.00"));
        e.setFuncionarioDesconto(manager);
        when(items.findItensDaVenda(13)).thenReturn(List.of());
        when(payments.findDivisaoDaVenda(13)).thenReturn(List.of());

        VendaDetalheDTO detail = service.detalhar(13);

        assertEquals(2, detail.idFuncionarioDesconto());
        assertEquals("Junior", detail.funcionarioDesconto());
        assertEquals(new BigDecimal("5.00"), detail.descontoValor());
        assertEquals("VALOR", detail.descontoTipo());
        assertEquals(4, detail.idResponsavel());
    }

    @Test
    void saleWithoutDiscountHasNoGrantor() {
        sale(14, TipoEvento.VENDA);
        when(items.findItensDaVenda(14)).thenReturn(List.of());
        when(payments.findDivisaoDaVenda(14)).thenReturn(List.of());

        VendaDetalheDTO detail = service.detalhar(14);

        assertNull(detail.idFuncionarioDesconto());
        assertNull(detail.funcionarioDesconto());
        assertEquals(BigDecimal.ZERO, detail.descontoValor());
    }

    @Test
    void eventThatIsNotASaleIsNotFound() {
        sale(12, TipoEvento.PERDA);

        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> service.detalhar(12)).getStatusCode());

        // D-T: o recebimento de fiado também não aparece como venda.
        sale(13, TipoEvento.RECEBIMENTO);
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> service.detalhar(13)).getStatusCode());
    }

    @Test
    void unknownSaleIsNotFound() {
        when(events.findById(99L)).thenReturn(Optional.empty());

        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> service.detalhar(99)).getStatusCode());
    }
}
