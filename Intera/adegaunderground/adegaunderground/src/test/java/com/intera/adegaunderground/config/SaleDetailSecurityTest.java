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

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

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
}
