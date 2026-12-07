package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.VendaDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Valores gravados na venda, desconto e pagamento dividido. */
class SalePaymentsTest {
    private EventoService service;
    private EventoRepository events;
    private ItemEventoRepository items;
    private EventoPagamentoRepository payments;
    private ClienteRepository clients;
    private Cliente client;
    private Funcionario discountGrantor;
    private FuncionarioRepository employees;

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private void logIn(String email, String... authorities) {
        // Todo usuário logado existe no cadastro (o executor é lido do banco pelo e-mail do token).
        if (employees != null && employees.findByEmail(email).isEmpty()) {
            Funcionario user = new Funcionario();
            user.setIdFuncionario(100);
            when(employees.findByEmail(email)).thenReturn(Optional.of(user));
        }
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                email, null, java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList()));
    }

    @BeforeEach
    void setUp() {
        service = new EventoService(mock(EstoqueNotifier.class));
        // D-Q / item 15: sem promoção vigente (mapa vazio) e composição do combo simulada.
        org.springframework.test.util.ReflectionTestUtils.setField(service, "promocaoAplicador",
                mock(PromocaoAplicador.class));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "eventoComboItemRepository",
                mock(com.intera.adegaunderground.repository.EventoComboItemRepository.class));
        events = mock(EventoRepository.class);
        ProdutoRepository products = mock(ProdutoRepository.class);
        items = mock(ItemEventoRepository.class);
        payments = mock(EventoPagamentoRepository.class);
        clients = mock(ClienteRepository.class);
        employees = mock(FuncionarioRepository.class);
        FormaPagamentoRepository methods = mock(FormaPagamentoRepository.class);
        ReflectionTestUtils.setField(service, "eventoRepository", events);
        ReflectionTestUtils.setField(service, "produtoRepository", products);
        ReflectionTestUtils.setField(service, "itemEventoRepository", items);
        ReflectionTestUtils.setField(service, "funcionarioRepository", employees);
        ReflectionTestUtils.setField(service, "clienteRepository", clients);
        ReflectionTestUtils.setField(service, "formaPagamentoRepository", methods);
        ReflectionTestUtils.setField(service, "eventoPagamentoRepository", payments);
        ReflectionTestUtils.setField(service, "entityManager", mock(jakarta.persistence.EntityManager.class));
        ReflectionTestUtils.setField(service, "movimentacaoEstoqueService", mock(MovimentacaoEstoqueService.class));
        CaixaService cashRegisters = mock(CaixaService.class);
        ReflectionTestUtils.setField(service, "caixaService", cashRegisters);
        Caixa openRegister = new Caixa();
        openRegister.setIdCaixa(5);
        when(cashRegisters.exigirCaixaAberto(5)).thenReturn(openRegister);

        when(employees.findById(1)).thenReturn(Optional.of(new Funcionario()));
        when(employees.findById(2)).thenReturn(Optional.of(new Funcionario()));
        discountGrantor = new Funcionario();
        discountGrantor.setIdFuncionario(9);
        when(employees.findByEmail("gerente@adega.com")).thenReturn(Optional.of(discountGrantor));
        logIn("gerente@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_DESCONTO,
                PermissaoCodigo.VENDAS_ATRIBUIR);
        client = new Cliente();
        client.setSaldoDevedor(BigDecimal.ZERO);
        client.setCompraFiado(true);   // venda fiado exige cliente liberado
        when(clients.findById(7)).thenReturn(Optional.of(client));
        when(events.save(any(Evento.class))).thenAnswer(i -> {
            Evento e = i.getArgument(0);
            e.setIdEvento(1);
            return e;
        });
        method(methods, "DINHEIRO", true, false);
        method(methods, "PIX", false, false);
        method(methods, "DEBITO", false, false);
        method(methods, "FIADO", false, true);

        Categoria category = new Categoria();
        category.setCategoria(CategoriaBebida.BEBIDA_UNIDADE);
        Produto product = new Produto();
        product.setIdProduto(1);
        product.setNome("Cerveja");
        product.setCategoria(category);
        product.setPreco(new BigDecimal("50.00"));
        product.setQtdUnidade(100);
        product.setQtdMinimo(0);
        when(products.findById(1)).thenReturn(Optional.of(product));
    }

    private static void method(FormaPagamentoRepository repo, String code, boolean cash, boolean debt) {
        FormaPagamento f = new FormaPagamento();
        f.setCodigo(code);
        f.setDescricao(code);
        f.setEhDinheiro(cash);
        f.setGeraSaldoDevedor(debt);
        when(repo.findByCodigoAndAtivoTrue(code)).thenReturn(Optional.of(f));
    }

    private VendaDTO sale(String extra, boolean paid, String form) {
        return JsonMapper.builder().build().readValue("""
                {"idCaixa":5,"idFuncionario":1,%s"formaPagamento":"%s","pago":%s,
                 "itens":[{"idProduto":1,"quantidade":2}]%s}
                """.formatted(paid ? "" : "\"idCliente\":7,", form, paid, extra), VendaDTO.class);
    }

    private List<EventoPagamento> savedPayments() {
        ArgumentCaptor<EventoPagamento> captor = ArgumentCaptor.forClass(EventoPagamento.class);
        verify(payments, atLeast(0)).save(captor.capture());
        return captor.getAllValues();
    }

    @Test
    void legacySaleStoresPricesAndTotals() {
        Evento event = service.salvarVenda(sale("", true, "PIX"));

        assertEquals(new BigDecimal("100.00"), event.getSubtotal());
        assertEquals(new BigDecimal("100.00"), event.getTotal());
        assertEquals(BigDecimal.ZERO.setScale(2), event.getDescontoValor());
        assertEquals(StatusVenda.CONCLUIDA, event.getStatus());
        assertFalse(event.getValoresEstimados());
        assertSame(discountGrantor, event.getExecutor());

        ArgumentCaptor<ItemEvento> item = ArgumentCaptor.forClass(ItemEvento.class);
        verify(items).save(item.capture());
        assertEquals(new BigDecimal("50.00"), item.getValue().getPrecoUnitario());
        assertEquals(new BigDecimal("100.00"), item.getValue().getSubtotalItem());

        List<EventoPagamento> saved = savedPayments();
        assertEquals(1, saved.size());
        assertEquals("PIX", saved.get(0).getFormaPagamento().getCodigo());
        assertEquals(new BigDecimal("100.00"), saved.get(0).getValorAplicado());
    }

    @Test
    void percentDiscountReducesTotalAndKeepsSubtotal() {
        Evento event = service.salvarVenda(sale(
                ",\"descontoTipo\":\"PERCENTUAL\",\"descontoValor\":10,\"idFuncionarioDesconto\":2", true, "PIX"));

        assertEquals(new BigDecimal("100.00"), event.getSubtotal());
        assertEquals(new BigDecimal("10.00"), event.getDescontoValor());
        assertEquals(new BigDecimal("10.00"), event.getDescontoPercentual());
        assertEquals(new BigDecimal("90.00"), event.getTotal());
        assertEquals(DescontoTipo.PERCENTUAL, event.getDescontoTipo());
        // O autorizador é o usuário logado, nunca o id que veio no corpo da requisição.
        assertSame(discountGrantor, event.getFuncionarioDesconto());
    }

    @Test
    void discountWithoutPermissionIsForbiddenAndNothingIsSaved() {
        logIn("vendedor@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_ATRIBUIR);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.salvarVenda(sale(
                ",\"descontoTipo\":\"VALOR\",\"descontoValor\":5,\"idFuncionarioDesconto\":2", true, "PIX")));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verifyNoInteractions(events, items, payments);
    }

    @Test
    void discountWithoutAnyLoggedUserIsForbidden() {
        SecurityContextHolder.clearContext();

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.salvarVenda(sale(
                ",\"descontoTipo\":\"VALOR\",\"descontoValor\":5", true, "PIX")));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void saleWithoutDiscountDoesNotNeedDiscountPermission() {
        logIn("vendedor@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_ATRIBUIR);

        Evento event = service.salvarVenda(sale("", true, "PIX"));

        assertNull(event.getFuncionarioDesconto());
        assertEquals(new BigDecimal("100.00"), event.getTotal());
    }

    @Test
    void fixedDiscountHigherThanSubtotalIsRejectedBeforeSaving() {
        assertThrows(IllegalArgumentException.class, () -> service.salvarVenda(sale(
                ",\"descontoTipo\":\"VALOR\",\"descontoValor\":100.01", true, "PIX")));
        verifyNoInteractions(events, items, payments);
    }

    @Test
    void fixedDiscountEqualToSubtotalLeavingZeroTotalIsRejectedBeforeSaving() {
        // Subtotal 2 × 50,00 = 100,00; desconto de R$ 100,00 zera o total.
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.salvarVenda(sale(
                ",\"descontoTipo\":\"VALOR\",\"descontoValor\":100.00", true, "PIX")));

        assertEquals("O total da venda deve ser maior que zero.", ex.getMessage());
        verifyNoInteractions(events, items, payments);
    }

    @Test
    void hundredPercentDiscountIsRejectedBeforeSaving() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.salvarVenda(sale(
                ",\"descontoTipo\":\"PERCENTUAL\",\"descontoValor\":100", true, "PIX")));

        assertEquals("O total da venda deve ser maior que zero.", ex.getMessage());
        verifyNoInteractions(events, items, payments);
    }

    @Test
    void discountValueWithoutTypeIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> service.salvarVenda(sale(",\"descontoValor\":5", true, "PIX")));
    }

    @Test
    void splitCashAndPixComputesChange() {
        Evento event = service.salvarVenda(sale("""
                ,"pagamentos":[{"forma":"DINHEIRO","valorRecebido":70},{"forma":"PIX","valorRecebido":40}]
                """, true, "DINHEIRO"));

        assertEquals("DINHEIRO+PIX", event.getFormaPagamento());
        assertTrue(event.getPago());
        List<EventoPagamento> saved = savedPayments();
        assertEquals(2, saved.size());
        assertEquals(new BigDecimal("70.00"), saved.get(0).getValorRecebido());
        assertEquals(new BigDecimal("60.00"), saved.get(0).getValorAplicado());
        assertEquals(new BigDecimal("10.00"), saved.get(0).getTroco());
        assertEquals(new BigDecimal("40.00"), saved.get(1).getValorAplicado());
        assertEquals(BigDecimal.ZERO.setScale(2), saved.get(1).getTroco());
    }

    @Test
    void splitThatDoesNotCoverTotalIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.salvarVenda(sale("""
                ,"pagamentos":[{"forma":"PIX","valorRecebido":40},{"forma":"DEBITO","valorRecebido":30}]
                """, true, "PIX")));
        verifyNoInteractions(events);
    }

    @Test
    void cardOrPixAboveRemainingIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.salvarVenda(sale("""
                ,"pagamentos":[{"forma":"PIX","valorRecebido":120}]
                """, true, "PIX")));
    }

    @Test
    void unknownPaymentMethodIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.salvarVenda(sale("""
                ,"pagamentos":[{"forma":"CHEQUE","valorRecebido":100}]
                """, true, "PIX")));
    }

    @Test
    void splitWithDebtPartRaisesCustomerBalanceByThatPartOnly() {
        Evento event = service.salvarVenda(sale("""
                ,"pagamentos":[{"forma":"PIX","valorRecebido":40},{"forma":"FIADO","valorRecebido":60}]
                """, false, "FIADO"));

        assertFalse(event.getPago());
        assertEquals(new BigDecimal("60.00"), client.getSaldoDevedor());
        verify(clients).save(client);
    }

    @Test
    void paidFlagThatContradictsSplitIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.salvarVenda(sale("""
                ,"pagamentos":[{"forma":"PIX","valorRecebido":40},{"forma":"FIADO","valorRecebido":60}]
                """, true, "PIX")));
    }

    @Test
    void legacyDebtSaleChargesDiscountedTotalToCustomer() {
        Evento event = service.salvarVenda(sale(
                ",\"descontoTipo\":\"VALOR\",\"descontoValor\":20", false, "FIADO"));

        assertEquals(new BigDecimal("80.00"), event.getTotal());
        assertEquals(new BigDecimal("80.00"), client.getSaldoDevedor());
        assertEquals("FIADO", savedPayments().get(0).getFormaPagamento().getCodigo());
    }

    @Test
    void debtSaleNeedsCustomerReleasedForCredit() {
        client.setCompraFiado(false);
        IllegalArgumentException total = assertThrows(IllegalArgumentException.class,
                () -> service.salvarVenda(sale("", false, "FIADO")));
        assertEquals("Este cliente não está liberado para comprar no fiado.", total.getMessage());

        client.setCompraFiado(null);
        IllegalArgumentException split = assertThrows(IllegalArgumentException.class, () -> service.salvarVenda(sale("""
                ,"pagamentos":[{"forma":"PIX","valorRecebido":40},{"forma":"FIADO","valorRecebido":60}]
                """, false, "FIADO")));
        assertEquals("Este cliente não está liberado para comprar no fiado.", split.getMessage());

        assertEquals(0, BigDecimal.ZERO.compareTo(client.getSaldoDevedor()));
        verify(events, never()).save(any());
        verify(clients, never()).save(any());
    }

    @Test
    void debtSaleWithReleasedCustomerPasses() {
        client.setCompraFiado(true);
        Evento event = service.salvarVenda(sale("", false, "FIADO"));
        assertFalse(event.getPago());
        assertEquals(new BigDecimal("100.00"), client.getSaldoDevedor());
    }

    @Test
    void inactiveEmployeeCannotLogIn() {
        FuncionarioRepository repo = mock(FuncionarioRepository.class);
        FuncionarioService auth = new FuncionarioService(repo, mock(PermissaoRepository.class), mock(PasswordEncoder.class));
        Funcionario f = new Funcionario();
        f.setSenhaCripto("segredo");
        f.setAtivo(false);
        when(repo.findByEmail("a@a.com")).thenReturn(Optional.of(f));
        assertTrue(auth.autenticar("a@a.com", "segredo").isEmpty());

        f.setAtivo(true);
        assertTrue(auth.autenticar("a@a.com", "segredo").isPresent());
    }
}
