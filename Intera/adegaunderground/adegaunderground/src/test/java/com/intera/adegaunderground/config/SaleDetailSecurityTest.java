package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.EventoController;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Devolucao;
import com.intera.adegaunderground.entity.FormaPagamento;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.EventoRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.CancelamentoVendaService;
import com.intera.adegaunderground.service.DevolucaoParcialService;
import com.intera.adegaunderground.service.EventoService;
import com.intera.adegaunderground.service.VendaConsultaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.VendaDetalheDTO;
import com.intera.adegaunderground.dto.VendaHistoricoDTO;
import com.intera.adegaunderground.entity.DescontoTipo;
import com.intera.adegaunderground.entity.Evento;
import com.intera.adegaunderground.entity.StatusVenda;
import com.intera.adegaunderground.entity.TipoEvento;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Histórico (GET /eventos/vendas/paginados) e detalhe da venda (GET /eventos/{id}) exigem vendas_historico.
 * Cancelamento (POST /eventos/{id}/cancelamento) exige vendas_cancelar.
 */
@WebMvcTest(EventoController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class SaleDetailSecurityTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private FilterChainProxy securityFilterChain;

    private MockMvc mvc;

    @MockitoBean
    private TokenService tokenService;

    @MockitoBean
    private FuncionarioRepository funcionarioRepository;

    @MockitoBean
    private EventoRepository eventoRepository;

    @MockitoBean
    private EventoService eventoService;

    @MockitoBean
    private VendaConsultaService vendaConsultaService;

    @MockitoBean
    private CancelamentoVendaService cancelamentoVendaService;

    @MockitoBean
    private DevolucaoParcialService devolucaoParcialService;

    @MockitoBean
    private com.intera.adegaunderground.service.CursorPaginationService pagination;

    private void loginAs(String email, String... permissions) {
        Funcionario user = new Funcionario();
        user.setEmail(email);
        user.setAtivo(true);
        Set<Permissao> granted = new HashSet<>();
        for (String code : permissions) {
            Permissao p = new Permissao();
            p.setPermissao(code);
            granted.add(p);
        }
        user.setPermissoes(granted);
        when(tokenService.validarToken("token-" + email)).thenReturn(email);
        when(funcionarioRepository.findByEmail(email)).thenReturn(Optional.of(user));
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
    }

    @Test
    void cashierWithoutSalesHistoryGets403() throws Exception {
        loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);

        mvc.perform(get("/eventos/5").header("Authorization", "Bearer token-joao@adega.com"))
                .andExpect(status().isForbidden());
    }

    @Test
    void userWithSalesHistoryGetsTheDetail() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO);

        mvc.perform(get("/eventos/5").header("Authorization", "Bearer token-junior@adega.com"))
                .andExpect(status().isOk());
        verify(vendaConsultaService).detalhar(5);
    }

    @Test
    void salesHistoryWithoutSalesHistoryPermissionGets403() throws Exception {
        loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_CANCELAR);

        mvc.perform(get("/eventos/vendas/paginados").header("Authorization", "Bearer token-joao@adega.com"))
                .andExpect(status().isForbidden());
        verify(vendaConsultaService, never()).listarHistorico(any(), anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    void salesHistoryPassesTheFiltersAndPaginationToTheService() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO);

        mvc.perform(get("/eventos/vendas/paginados").header("Authorization", "Bearer token-junior@adega.com")
                        .param("cursor", "abc").param("limit", "10").param("idVenda", "42")
                        .param("dataInicio", "2026-12-01").param("dataFim", "2026-12-04")
                        .param("idResponsavel", "4").param("idCaixa", "5"))
                .andExpect(status().isOk());
        verify(vendaConsultaService).listarHistorico("abc", 10, 42,
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4), 4, 5);
    }

    // Contrato: os campos novos de desconto entram sem tirar nem renomear os anteriores.
    @Test
    void saleDetailShowsWhoGrantedTheDiscountAndKeepsTheOldFields() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        Funcionario seller = new Funcionario();
        seller.setIdFuncionario(4);
        seller.setNomeUsuario("João Victor");
        Funcionario manager = new Funcionario();
        manager.setIdFuncionario(2);
        manager.setNomeUsuario("Junior");
        Evento sale = new Evento();
        sale.setIdEvento(5);
        sale.setTipo(TipoEvento.VENDA);
        sale.setStatus(StatusVenda.CONCLUIDA);
        sale.setFuncionario(seller);
        sale.setSubtotal(new BigDecimal("55.00"));
        sale.setDescontoTipo(DescontoTipo.PERCENTUAL);
        sale.setDescontoPercentual(new BigDecimal("10.00"));
        sale.setDescontoValor(new BigDecimal("5.50"));
        sale.setFuncionarioDesconto(manager);
        sale.setTotal(new BigDecimal("49.50"));
        when(vendaConsultaService.detalhar(5)).thenReturn(VendaDetalheDTO.de(sale, List.of(), List.of()));

        mvc.perform(get("/eventos/5").header("Authorization", "Bearer token-junior@adega.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idFuncionarioDesconto").value(2))
                .andExpect(jsonPath("$.funcionarioDesconto").value("Junior"))
                .andExpect(jsonPath("$.descontoTipo").value("PERCENTUAL"))
                .andExpect(jsonPath("$.descontoPercentual").value(10.00))
                .andExpect(jsonPath("$.descontoValor").value(5.50))
                .andExpect(jsonPath("$.subtotal").value(55.00))
                .andExpect(jsonPath("$.total").value(49.50))
                .andExpect(jsonPath("$.idResponsavel").value(4))
                .andExpect(jsonPath("$.responsavel").value("João Victor"))
                .andExpect(jsonPath("$.status").value("CONCLUIDA"))
                .andExpect(jsonPath("$.idFuncionarioCancelamento").hasJsonPath())
                .andExpect(jsonPath("$.funcionarioCancelamento").hasJsonPath())
                .andExpect(jsonPath("$.itens").isArray())
                .andExpect(jsonPath("$.pagamentos").isArray());
    }

    @Test
    void saleDetailWithoutDiscountSendsTheGrantorAsNull() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        Funcionario seller = new Funcionario();
        seller.setIdFuncionario(4);
        Evento sale = new Evento();
        sale.setIdEvento(6);
        sale.setTipo(TipoEvento.VENDA);
        sale.setFuncionario(seller);
        when(vendaConsultaService.detalhar(6)).thenReturn(VendaDetalheDTO.de(sale, List.of(), List.of()));

        mvc.perform(get("/eventos/6").header("Authorization", "Bearer token-junior@adega.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idFuncionarioDesconto").value(nullValue()))
                .andExpect(jsonPath("$.funcionarioDesconto").value(nullValue()))
                .andExpect(jsonPath("$.descontoValor").value(0));
    }

    @Test
    void salesHistoryRowCarriesTheDiscountAndKeepsTheOldFields() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        VendaHistoricoDTO row = new VendaHistoricoDTO(35, LocalDateTime.of(2026, 12, 3, 21, 0), "CONCLUIDA",
                4, "João Victor", 5, new BigDecimal("45.00"), new BigDecimal("5.00"), "Dinheiro + Pix", false);
        when(vendaConsultaService.listarHistorico(null, 20, null, null, null, null, null))
                .thenReturn(new CursorPage<>(List.of(row), null, false, 20));

        mvc.perform(get("/eventos/vendas/paginados").header("Authorization", "Bearer token-junior@adega.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].descontoValor").value(5.00))
                .andExpect(jsonPath("$.content[0].id").value(35))
                .andExpect(jsonPath("$.content[0].dataHora").value("2026-12-03T21:00:00"))
                .andExpect(jsonPath("$.content[0].status").value("CONCLUIDA"))
                .andExpect(jsonPath("$.content[0].idResponsavel").value(4))
                .andExpect(jsonPath("$.content[0].responsavel").value("João Victor"))
                .andExpect(jsonPath("$.content[0].idCaixa").value(5))
                .andExpect(jsonPath("$.content[0].total").value(45.00))
                .andExpect(jsonPath("$.content[0].formaPagamento").value("Dinheiro + Pix"))
                .andExpect(jsonPath("$.content[0].valoresEstimados").value(false))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void salesHistoryWithoutParametersUsesTheDefaults() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO);

        mvc.perform(get("/eventos/vendas/paginados").header("Authorization", "Bearer token-junior@adega.com"))
                .andExpect(status().isOk());
        verify(vendaConsultaService).listarHistorico(null, 20, null, null, null, null, null);
    }

    private static final String RETURN_BODY = "{\"motivo\":\"trincada\",\"idCaixa\":5,\"formaReembolso\":\"PIX\","
            + "\"valorTotal\":10,\"itens\":[{\"idProduto\":7,\"quantidade\":1,\"valor\":10,\"retornaEstoque\":true}]}";

    @Test
    void partialReturnRequiresTheCancelPermission() throws Exception {
        loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_HISTORICO);

        mvc.perform(post("/eventos/10/devolucoes").header("Authorization", "Bearer token-joao@adega.com")
                        .contentType(MediaType.APPLICATION_JSON).content(RETURN_BODY))
                .andExpect(status().isForbidden());
        verify(devolucaoParcialService, never()).registrar(any(), any());
    }

    @Test
    void partialReturnWithCancelPermissionIsCreated() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_CANCELAR);
        Devolucao d = new Devolucao();
        d.setIdDevolucao(77);
        d.setIdEvento(10);
        Caixa c = new Caixa();
        c.setIdCaixa(5);
        d.setCaixa(c);
        Funcionario f = new Funcionario();
        f.setIdFuncionario(3);
        d.setFuncionario(f);
        FormaPagamento pix = new FormaPagamento();
        pix.setCodigo("PIX");
        d.setFormaReembolso(pix);
        when(devolucaoParcialService.registrar(eq(10), any())).thenReturn(d);

        mvc.perform(post("/eventos/10/devolucoes").header("Authorization", "Bearer token-junior@adega.com")
                        .contentType(MediaType.APPLICATION_JSON).content(RETURN_BODY))
                .andExpect(status().isCreated());
    }

    @Test
    void partialReturnWithoutItemsOrWithInvalidValuesIsRejected() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_CANCELAR);

        for (String body : new String[]{
                RETURN_BODY.replace("\"itens\":[{\"idProduto\":7,\"quantidade\":1,\"valor\":10,\"retornaEstoque\":true}]",
                        "\"itens\":[]"),
                RETURN_BODY.replace("\"quantidade\":1", "\"quantidade\":0"),
                RETURN_BODY.replace("\"valor\":10,", "\"valor\":-1,"),
                RETURN_BODY.replace(",\"retornaEstoque\":true", ""),
                RETURN_BODY.replace("\"motivo\":\"trincada\"", "\"motivo\":\" \""),
                RETURN_BODY.replace("\"idCaixa\":5,", "")}) {
            mvc.perform(post("/eventos/10/devolucoes").header("Authorization", "Bearer token-junior@adega.com")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verify(devolucaoParcialService, never()).registrar(any(), any());
    }

    @Test
    void cancellationWithoutCancelPermissionGets403() throws Exception {
        loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_HISTORICO);

        mvc.perform(post("/eventos/5/cancelamento").header("Authorization", "Bearer token-joao@adega.com")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"x\",\"idCaixa\":1}"))
                .andExpect(status().isForbidden());
        verify(cancelamentoVendaService, never()).cancelarTotal(any(), any());
    }

    @Test
    void cancellationWithCancelPermissionReachesTheService() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_CANCELAR);

        mvc.perform(post("/eventos/5/cancelamento").header("Authorization", "Bearer token-junior@adega.com")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"cliente desistiu\",\"idCaixa\":1}"))
                .andExpect(status().isOk());
        verify(cancelamentoVendaService).cancelarTotal(eq(5), any());
    }

    @Test
    void cancellationWithoutReasonIsRejected() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_CANCELAR);

        mvc.perform(post("/eventos/5/cancelamento").header("Authorization", "Bearer token-junior@adega.com")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\" \"}"))
                .andExpect(status().isBadRequest());
        verify(cancelamentoVendaService, never()).cancelarTotal(any(), any());
    }

    // D-Q: os itens do detalhe trazem o preço cheio, o desconto da promoção e a promoção (campos novos).
    @Test
    void saleDetailItemsCarryThePromotion() throws Exception {
        loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        Funcionario seller = new Funcionario();
        seller.setIdFuncionario(4);
        Evento sale = new Evento();
        sale.setIdEvento(7);
        sale.setTipo(TipoEvento.VENDA);
        sale.setStatus(StatusVenda.CONCLUIDA);
        sale.setFuncionario(seller);
        com.intera.adegaunderground.entity.Produto beer = new com.intera.adegaunderground.entity.Produto();
        beer.setIdProduto(1);
        beer.setNome("Cerveja");
        com.intera.adegaunderground.entity.Promocao promo = new com.intera.adegaunderground.entity.Promocao();
        promo.setIdPromocao(40);
        promo.setNome("Semana da cerveja");
        com.intera.adegaunderground.entity.ItemEvento withPromo = new com.intera.adegaunderground.entity.ItemEvento();
        withPromo.setProduto(beer);
        withPromo.setQuantidade(3);
        withPromo.setPrecoCheio(new BigDecimal("9.99"));
        withPromo.setPrecoUnitario(new BigDecimal("8.99"));
        withPromo.setSubtotalItem(new BigDecimal("26.97"));
        withPromo.setDescontoPromocao(new BigDecimal("3.00"));
        withPromo.setPromocao(promo);
        // Item antigo (antes da 018): sem preço cheio; o detalhe repete o unitário e desconto 0.
        com.intera.adegaunderground.entity.ItemEvento old = new com.intera.adegaunderground.entity.ItemEvento();
        old.setProduto(beer);
        old.setQuantidade(1);
        old.setPrecoUnitario(new BigDecimal("9.50"));
        old.setSubtotalItem(new BigDecimal("9.50"));
        when(vendaConsultaService.detalhar(7)).thenReturn(VendaDetalheDTO.de(sale, List.of(
                com.intera.adegaunderground.dto.ItemVendaDetalheDTO.de(withPromo),
                com.intera.adegaunderground.dto.ItemVendaDetalheDTO.de(old)), List.of()));

        mvc.perform(get("/eventos/7").header("Authorization", "Bearer token-junior@adega.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itens[0].precoUnitario").value(8.99))
                .andExpect(jsonPath("$.itens[0].subtotal").value(26.97))
                .andExpect(jsonPath("$.itens[0].precoCheio").value(9.99))
                .andExpect(jsonPath("$.itens[0].descontoPromocao").value(3.00))
                .andExpect(jsonPath("$.itens[0].idPromocao").value(40))
                .andExpect(jsonPath("$.itens[0].promocao").value("Semana da cerveja"))
                .andExpect(jsonPath("$.itens[1].precoCheio").value(9.50))
                .andExpect(jsonPath("$.itens[1].descontoPromocao").value(0))
                .andExpect(jsonPath("$.itens[1].idPromocao").value(org.hamcrest.Matchers.nullValue()));
    }

    // Contrato da main: GET /eventos/paginados continua no ar, ao lado de /eventos/vendas/paginados.
    @Test
    void mainSalesCursorRouteDelegatesToPaginationAndKeepsItsJson() throws Exception {
        loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        var row = new com.intera.adegaunderground.dto.HistoricoVendaDTO(
                12, LocalDateTime.of(2026, 12, 3, 14, 30), "PIX", true, "Maria", "Joao Victor");
        when(pagination.findSales("abc", 5, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3)))
                .thenReturn(new CursorPage<>(List.of(row), "prox", true, 5));

        mvc.perform(get("/eventos/paginados")
                        .param("cursor", "abc").param("limit", "5")
                        .param("dataInicio", "2026-12-01").param("dataFim", "2026-12-03")
                        .header("Authorization", "Bearer token-joao@adega.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].idEvento").value(12))
                .andExpect(jsonPath("$.content[0].formaPagamento").value("PIX"))
                .andExpect(jsonPath("$.content[0].pago").value(true))
                .andExpect(jsonPath("$.content[0].cliente").value("Maria"))
                .andExpect(jsonPath("$.content[0].funcionario").value("Joao Victor"))
                .andExpect(jsonPath("$.nextCursor").value("prox"))
                .andExpect(jsonPath("$.hasNext").value(true));
        verify(vendaConsultaService, never()).listarHistorico(any(), anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    void mainSalesCursorRouteUsesDefaultsAndNeedsLogin() throws Exception {
        mvc.perform(get("/eventos/paginados")).andExpect(status().isUnauthorized());

        loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(pagination.findSales(null, 20, null, null)).thenReturn(new CursorPage<>(List.of(), null, false, 20));
        mvc.perform(get("/eventos/paginados").header("Authorization", "Bearer token-joao@adega.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasNext").value(false));
        verify(pagination).findSales(null, 20, null, null);
    }
}
