package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.VendaDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Venda vinculada a um caixa, com responsável escolhido e executor vindo do token. */
class SaleCashRegisterTest {
    private EventoService service;
    private EventoRepository events;
    private FuncionarioRepository employees;
    private CaixaService cashRegisters;
    private Caixa register;
    private Funcionario operator;
    private Funcionario colleague;

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static void logIn(String email, String... authorities) {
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
        employees = mock(FuncionarioRepository.class);
        cashRegisters = mock(CaixaService.class);
        FormaPagamentoRepository methods = mock(FormaPagamentoRepository.class);
        ReflectionTestUtils.setField(service, "eventoRepository", events);
        ReflectionTestUtils.setField(service, "produtoRepository", products);
        ReflectionTestUtils.setField(service, "itemEventoRepository", mock(ItemEventoRepository.class));
        ReflectionTestUtils.setField(service, "funcionarioRepository", employees);
        ReflectionTestUtils.setField(service, "clienteRepository", mock(ClienteRepository.class));
        ReflectionTestUtils.setField(service, "formaPagamentoRepository", methods);
        ReflectionTestUtils.setField(service, "eventoPagamentoRepository", mock(EventoPagamentoRepository.class));
        ReflectionTestUtils.setField(service, "entityManager", mock(jakarta.persistence.EntityManager.class));
        ReflectionTestUtils.setField(service, "movimentacaoEstoqueService", mock(MovimentacaoEstoqueService.class));
        ReflectionTestUtils.setField(service, "caixaService", cashRegisters);

        register = new Caixa();
        register.setIdCaixa(5);
        when(cashRegisters.exigirCaixaAberto(5)).thenReturn(register);

        operator = new Funcionario();
        operator.setIdFuncionario(1);
        colleague = new Funcionario();
        colleague.setIdFuncionario(2);
        when(employees.findByEmail("joao@adega.com")).thenReturn(Optional.of(operator));
        when(employees.findById(2)).thenReturn(Optional.of(colleague));

        when(events.save(any(Evento.class))).thenAnswer(i -> {
            Evento e = i.getArgument(0);
            e.setIdEvento(1);
            return e;
        });
        FormaPagamento pix = new FormaPagamento();
        pix.setCodigo("PIX");
        pix.setDescricao("PIX");
        pix.setEhDinheiro(false);
        pix.setGeraSaldoDevedor(false);
        when(methods.findByCodigoAndAtivoTrue("PIX")).thenReturn(Optional.of(pix));

        Categoria category = new Categoria();
        category.setCategoria(CategoriaBebida.BEBIDA_UNIDADE);
        Produto product = new Produto();
        product.setIdProduto(1);
        product.setNome("Cerveja");
        product.setCategoria(category);
        product.setPreco(new BigDecimal("10.00"));
        product.setQtdUnidade(50);
        product.setQtdMinimo(0);
        when(products.findById(1)).thenReturn(Optional.of(product));
    }

    private VendaDTO sale(String registerAndEmployee) {
        return JsonMapper.builder().build().readValue("""
                {%s"formaPagamento":"PIX","pago":true,"itens":[{"idProduto":1,"quantidade":1}]}
                """.formatted(registerAndEmployee), VendaDTO.class);
    }

    @Test
    void saleIsLinkedToTheChosenRegisterAndTheLoggedInOperator() {
        logIn("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);

        Evento event = service.salvarVenda(sale("\"idCaixa\":5,"));

        assertSame(register, event.getCaixa());
        assertEquals(5, event.getIdCaixa());
        assertSame(operator, event.getExecutor());
        assertSame(operator, event.getFuncionario());
    }

    @Test
    void responsibleCanBeAnotherEmployeeWithPermissionAndOperatorIsStillRecorded() {
        logIn("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_ATRIBUIR);

        Evento event = service.salvarVenda(sale("\"idCaixa\":5,\"idFuncionario\":2,"));

        assertSame(colleague, event.getFuncionario());
        assertSame(operator, event.getExecutor());
    }

    @Test
    void choosingYourselfAsResponsibleDoesNotNeedThePermission() {
        logIn("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);

        Evento event = service.salvarVenda(sale("\"idCaixa\":5,\"idFuncionario\":1,"));

        assertSame(operator, event.getFuncionario());
    }

    @Test
    void responsibleOtherThanTheOperatorRequiresPermission() {
        logIn("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.salvarVenda(sale("\"idCaixa\":5,\"idFuncionario\":2,")));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(events, never()).save(any(Evento.class));
    }

    @Test
    void deactivatedResponsibleIsRejected() {
        colleague.setAtivo(false);
        logIn("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_ATRIBUIR);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.salvarVenda(sale("\"idCaixa\":5,\"idFuncionario\":2,")));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(events, never()).save(any(Evento.class));
    }

    @Test
    void saleWithoutAValidRegisterIsNotSaved() {
        logIn("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(cashRegisters.exigirCaixaAberto(9))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Este caixa está fechado."));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.salvarVenda(sale("\"idCaixa\":9,")));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(events, never()).save(any(Evento.class));
    }

    @Test
    void saleBodyCannotImpersonateAnotherOperator() {
        // O corpo só escolhe o responsável; o executor é sempre quem está logado.
        logIn("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_ATRIBUIR);

        Evento event = service.salvarVenda(sale("\"idCaixa\":5,\"idFuncionario\":2,"));

        assertNotSame(event.getFuncionario(), event.getExecutor());
        assertEquals(1, event.getExecutor().getIdFuncionario());
    }
}
