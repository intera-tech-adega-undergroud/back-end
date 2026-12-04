package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.DashboardController;
import com.intera.adegaunderground.dto.EscopoDashboardDTO;
import com.intera.adegaunderground.dto.PontoSerieDashboardDTO;
import com.intera.adegaunderground.dto.ReposicaoProdutoDTO;
import com.intera.adegaunderground.dto.ResumoVendasDashboardDTO;
import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.DashboardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rotas do dashboard (item 12): permissões, parâmetros e o formato do JSON. */
@WebMvcTest(DashboardController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class DashboardControllerTest {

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
    private DashboardService dashboardService;

    private static final String RESUMO = "/eventos/dashboard/resumo";
    private static final String REPOSICAO = "/eventos/dashboard/reposicao";

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        when(dashboardService.reposicao()).thenReturn(List.of());
    }

    private String loginAs(String email, String... permissions) {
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
        return "Bearer token-" + email;
    }

    private static ResumoVendasDashboardDTO sample() {
        return new ResumoVendasDashboardDTO(new EscopoDashboardDTO("CAIXA", 5), LocalDate.of(2026, 12, 4),
                LocalDate.of(2026, 12, 4), new BigDecimal("150.00"), new BigDecimal("10.00"), new BigDecimal("140.00"),
                6, 14, 1,
                List.of(new TotalFormaPagamentoDTO("DINHEIRO", "Dinheiro", true, false, 3L, new BigDecimal("80.00"),
                        new BigDecimal("5.00"))),
                new BigDecimal("40.00"), new BigDecimal("30.00"), "HORA",
                List.of(new PontoSerieDashboardDTO(LocalDateTime.of(2026, 12, 4, 14, 0), 6, new BigDecimal("150.00"),
                        new BigDecimal("10.00"), new BigDecimal("140.00"))));
    }

    @Test
    void withoutTokenBothRoutesGive401() throws Exception {
        mvc.perform(get(RESUMO)).andExpect(status().isUnauthorized());
        mvc.perform(get(REPOSICAO)).andExpect(status().isUnauthorized());
        verifyNoInteractions(dashboardService);
    }

    @Test
    void summaryNeedsSalesHistory() throws Exception {
        String stock = loginAs("estoque@adega.com", PermissaoCodigo.ESTOQUE_VER, PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        String seller = loginAs("vendedor@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        String manager = loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO);

        mvc.perform(get(RESUMO).header("Authorization", stock)).andExpect(status().isForbidden());
        mvc.perform(get(RESUMO).header("Authorization", seller)).andExpect(status().isForbidden());
        verifyNoInteractions(dashboardService);
        mvc.perform(get(RESUMO).header("Authorization", manager)).andExpect(status().isOk());
    }

    @Test
    void restockAcceptsSalesHistoryOrStockView() throws Exception {
        when(dashboardService.reposicao()).thenReturn(List.of(new ReposicaoProdutoDTO(3, "Red Label",
                "BEBIDA_UNIDADE", -2, 2, "CRITICAL", "Estoque negativo, provável entrada não registrada")));

        for (String code : new String[]{PermissaoCodigo.VENDAS_HISTORICO, PermissaoCodigo.ESTOQUE_VER}) {
            mvc.perform(get(REPOSICAO).header("Authorization", loginAs(code + "@adega.com", code)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].gravidade").value("CRITICAL"))
                    .andExpect(jsonPath("$[0].saldo").value(-2));
        }
        mvc.perform(get(REPOSICAO).header("Authorization",
                        loginAs("vendedor@adega.com", PermissaoCodigo.VENDAS_REGISTRAR)))
                .andExpect(status().isForbidden());
    }

    @Test
    void summaryPassesTheParametersAndReturnsTheContract() throws Exception {
        when(dashboardService.resumoVendas(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 4), "CAIXA", 5))
                .thenReturn(sample());

        mvc.perform(get(RESUMO).header("Authorization", loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO))
                        .param("dataInicio", "2026-12-04").param("dataFim", "2026-12-04")
                        .param("escopo", "CAIXA").param("idCaixa", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.escopo.tipo").value("CAIXA"))
                .andExpect(jsonPath("$.escopo.idCaixa").value(5))
                .andExpect(jsonPath("$.dataInicio").value("2026-12-04"))
                .andExpect(jsonPath("$.faturamentoLiquido").value(140.00))
                .andExpect(jsonPath("$.faturamentoBruto").value(150.00))
                .andExpect(jsonPath("$.devolucoes").value(10.00))
                .andExpect(jsonPath("$.quantidadeCanceladas").value(1))
                .andExpect(jsonPath("$.formasPagamento[0].forma").value("DINHEIRO"))
                .andExpect(jsonPath("$.fiado").value(40.00))
                .andExpect(jsonPath("$.semFormaRegistrada").value(30.00))
                .andExpect(jsonPath("$.granularidadeSerie").value("HORA"))
                .andExpect(jsonPath("$.serie[0].inicio").value("2026-12-04T14:00:00"))
                .andExpect(jsonPath("$.serie[0].faturamentoLiquido").value(140.00));
    }

    @Test
    void withoutParametersTheServiceDecidesTodayAndStore() throws Exception {
        mvc.perform(get(RESUMO).header("Authorization", loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO)))
                .andExpect(status().isOk());
        verify(dashboardService).resumoVendas(null, null, null, null);
    }

    @Test
    void otherPersonsRegisterGives403FromTheService() throws Exception {
        when(dashboardService.resumoVendas(any(), any(), any(), any())).thenThrow(
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Você só pode ver o dashboard do seu próprio caixa."));

        mvc.perform(get(RESUMO).header("Authorization", loginAs("joao@adega.com", PermissaoCodigo.VENDAS_HISTORICO))
                        .param("escopo", "CAIXA").param("idCaixa", "6"))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidParametersGive400() throws Exception {
        String auth = loginAs("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        mvc.perform(get(RESUMO).header("Authorization", auth).param("dataInicio", "04/12/2026"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(RESUMO).header("Authorization", auth).param("idCaixa", "abc"))
                .andExpect(status().isBadRequest());

        when(dashboardService.resumoVendas(null, null, "CAIXA", null))
                .thenThrow(new IllegalArgumentException("O escopo CAIXA exige idCaixa maior que zero."));
        mvc.perform(get(RESUMO).header("Authorization", auth).param("escopo", "CAIXA"))
                .andExpect(status().isBadRequest());
    }
}
