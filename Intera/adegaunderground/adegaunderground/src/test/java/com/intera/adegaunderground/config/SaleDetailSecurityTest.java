package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.EventoController;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.EventoRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.CancelamentoVendaService;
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

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Detalhe da venda (GET /eventos/{id}) exige vendas_historico, como o resto do histórico.
 * Cancelamento (POST /eventos/{id}/cancelamento) exige vendas_cancelar (provisório até a decisão da devolução).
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
