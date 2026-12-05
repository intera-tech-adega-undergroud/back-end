package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.CaixaController;
import com.intera.adegaunderground.dto.CaixaDTO;
import com.intera.adegaunderground.dto.RelatorioCaixaDTO;
import com.intera.adegaunderground.repository.DescontosCaixa;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.MovimentoCaixa;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.TipoMovimentoCaixa;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.CaixaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Nenhuma resposta de segurança pode usar sendError: no contêiner real ela é redespachada para /error, onde não há
 * autenticação, e o status vira 401 (foi o que fez toda negação por permissão virar 401). Aqui isso aparece como
 * errorMessage preenchida no response; com setStatus ela fica nula.
 *
 * O front volta para o login em 401. Por isso 401 só pode significar "sem login ou token inválido";
 * falta de permissão tem que continuar 403 (senão o usuário é deslogado ao abrir uma tela proibida).
 */
@WebMvcTest(CaixaController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class SecurityStatusCodesTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private FilterChainProxy securityFilterChain;

    // Só a cadeia de segurança, como na aplicação (o JwtFilter roda dentro dela, não como filtro avulso).
    private MockMvc mvc;

    @MockitoBean
    private TokenService tokenService;

    @MockitoBean
    private FuncionarioRepository funcionarioRepository;

    @MockitoBean
    private CaixaService caixaService;

    private void loginAs(String email, boolean active, String... permissions) {
        Funcionario user = new Funcionario();
        user.setEmail(email);
        user.setAtivo(active);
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

    private static ResultMatcher semSendError() {
        return result -> assertNull(result.getResponse().getErrorMessage(),
                "a resposta usou sendError, que é redespachada para /error e perde o status");
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        when(tokenService.validarToken("lixo")).thenReturn(null);
    }

    @Test
    void loggedInUserWithoutPermissionGets403() throws Exception {
        loginAs("joao@adega.com", true, PermissaoCodigo.VENDAS_REGISTRAR);

        mvc.perform(post("/caixas").header("Authorization", "Bearer token-joao@adega.com")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fundoInicial\":10}"))
                .andExpect(status().isForbidden())
                .andExpect(semSendError());
    }

    @Test
    void loggedInUserWithPermissionPasses() throws Exception {
        loginAs("junior@adega.com", true, PermissaoCodigo.CAIXA_ABRIR_FECHAR, PermissaoCodigo.VENDAS_REGISTRAR);

        mvc.perform(get("/caixas/abertos").header("Authorization", "Bearer token-junior@adega.com"))
                .andExpect(status().isOk());
    }

    @Test
    void missingTokenGets401() throws Exception {
        mvc.perform(get("/caixas/abertos")).andExpect(status().isUnauthorized())
                .andExpect(semSendError());
    }

    @Test
    void invalidTokenGets401() throws Exception {
        mvc.perform(get("/caixas/abertos").header("Authorization", "Bearer lixo"))
                .andExpect(status().isUnauthorized())
                .andExpect(semSendError());
    }

    @Test
    void deactivatedUserGets401() throws Exception {
        loginAs("antigo@adega.com", false, PermissaoCodigo.VENDAS_REGISTRAR);

        mvc.perform(get("/caixas/abertos").header("Authorization", "Bearer token-antigo@adega.com"))
                .andExpect(status().isUnauthorized())
                .andExpect(semSendError());
    }

    private static MovimentoCaixa movement(TipoMovimentoCaixa type) {
        Funcionario f = new Funcionario();
        f.setIdFuncionario(3);
        Caixa c = new Caixa();
        c.setIdCaixa(5);
        MovimentoCaixa m = new MovimentoCaixa();
        m.setCaixa(c);
        m.setTipo(type);
        m.setValor(BigDecimal.TEN);
        m.setMotivo("x");
        m.setFuncionario(f);
        return m;
    }

    // Sangria e entrada: caixa_movimentar (abrir/fechar o caixa não basta).
    @Test
    void cashMovementsRequireTheCashMovementPermission() throws Exception {
        when(caixaService.registrarSangria(eq(5), any(), any())).thenReturn(movement(TipoMovimentoCaixa.SANGRIA));
        when(caixaService.registrarEntradaAdicional(eq(5), any(), any()))
                .thenReturn(movement(TipoMovimentoCaixa.ENTRADA_ADICIONAL));
        loginAs("joao@adega.com", true, PermissaoCodigo.CAIXA_ABRIR_FECHAR, PermissaoCodigo.VENDAS_REGISTRAR);
        loginAs("junior@adega.com", true, PermissaoCodigo.CAIXA_MOVIMENTAR);

        for (String path : new String[]{"/caixas/5/sangrias", "/caixas/5/entradas"}) {
            mvc.perform(post(path).header("Authorization", "Bearer token-joao@adega.com")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"valor\":10,\"motivo\":\"x\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(semSendError());
            mvc.perform(post(path).header("Authorization", "Bearer token-junior@adega.com")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"valor\":10,\"motivo\":\"x\"}"))
                    .andExpect(status().isCreated());
        }
    }

    // Relatório e listagem: qualquer permissão de caixa ou de venda entra; quem vê o quê é decidido no
    // CaixaService (próprio caixa x qualquer um). A regra com {id:\d+} não pode capturar /caixas/abertos.
    @Test
    void registerReportAndListingNeedACashOrSalesPermission() throws Exception {
        loginAs("estoquista@adega.com", true, PermissaoCodigo.PRODUTOS_VER, PermissaoCodigo.ESTOQUE_VER);
        for (String code : new String[]{PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.CAIXA_ABRIR_FECHAR,
                PermissaoCodigo.CAIXA_MOVIMENTAR}) {
            loginAs(code + "@adega.com", true, code);
        }

        for (String path : new String[]{"/caixas/5", "/caixas/paginados", "/caixas/abertos"}) {
            mvc.perform(get(path).header("Authorization", "Bearer token-estoquista@adega.com"))
                    .andExpect(status().isForbidden())
                    .andExpect(semSendError());
            for (String code : new String[]{PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.CAIXA_ABRIR_FECHAR,
                    PermissaoCodigo.CAIXA_MOVIMENTAR}) {
                mvc.perform(get(path).header("Authorization", "Bearer token-" + code + "@adega.com"))
                        .andExpect(status().isOk());
            }
        }
    }

    private static Caixa closedRegister(Funcionario owner) {
        Caixa c = new Caixa();
        c.setIdCaixa(5);
        c.setResponsavel(owner);
        c.setFundoInicial(new BigDecimal("100.00"));
        c.setStatus(com.intera.adegaunderground.entity.StatusCaixa.FECHADO);
        return c;
    }

    // D-J: o fechamento e o relatório trazem os descontos das vendas CONCLUIDAS do caixa (campos novos).
    @Test
    void closingAndReportCarryTheRegisterDiscounts() throws Exception {
        loginAs("junior@adega.com", true, PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        Funcionario owner = new Funcionario();
        owner.setIdFuncionario(3);
        owner.setNomeUsuario("Junior");
        DescontosCaixa discounts = new DescontosCaixa(5, new BigDecimal("12.50"), 3L);
        when(caixaService.fechar(eq(5), any())).thenReturn(closedRegister(owner));
        when(caixaService.descontos(5)).thenReturn(discounts);
        when(caixaService.totaisPorForma(5)).thenReturn(List.of());
        when(caixaService.relatorio(5)).thenReturn(new RelatorioCaixaDTO(
                CaixaDTO.de(closedRegister(owner), null, discounts, List.of()), null, 3, "Junior", List.of()));

        mvc.perform(patch("/caixas/5/fechar").header("Authorization", "Bearer token-junior@adega.com")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"valorContado\":100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalDescontos").value(12.50))
                .andExpect(jsonPath("$.quantidadeVendasComDesconto").value(3))
                .andExpect(jsonPath("$.fundoInicial").value(100.00))
                .andExpect(jsonPath("$.pagamentos").isArray());
        mvc.perform(get("/caixas/5").header("Authorization", "Bearer token-junior@adega.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caixa.totalDescontos").value(12.50))
                .andExpect(jsonPath("$.caixa.quantidadeVendasComDesconto").value(3))
                .andExpect(jsonPath("$.fechadoPor").value("Junior"));
    }

    @Test
    void registerListingPassesTheFiltersToTheService() throws Exception {
        loginAs("junior@adega.com", true, PermissaoCodigo.CAIXA_ABRIR_FECHAR);

        mvc.perform(get("/caixas/paginados").header("Authorization", "Bearer token-junior@adega.com")
                        .param("cursor", "abc").param("limit", "10").param("status", "FECHADO")
                        .param("dataInicio", "2026-12-01").param("dataFim", "2026-12-04").param("idResponsavel", "4"))
                .andExpect(status().isOk());
        verify(caixaService).listar("abc", 10, "FECHADO", java.time.LocalDate.of(2026, 12, 1),
                java.time.LocalDate.of(2026, 12, 4), 4);
    }

    // 016/D-V: fechamento e relatório expõem o fiado recebido no caixa, sem mexer nos campos de venda.
    @Test
    void closingAndReportCarryTheFiadoReceipts() throws Exception {
        loginAs("junior@adega.com", true, PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        Funcionario owner = new Funcionario();
        owner.setIdFuncionario(3);
        owner.setNomeUsuario("Junior");
        com.intera.adegaunderground.repository.ResumoCaixa summary =
                org.mockito.Mockito.mock(com.intera.adegaunderground.repository.ResumoCaixa.class);
        when(summary.getRecebimentosDinheiro()).thenReturn(new BigDecimal("100.00"));
        when(summary.getRecebimentosEletronicos()).thenReturn(new BigDecimal("40.00"));
        when(summary.getRecebimentosFiadoDinheiro()).thenReturn(new BigDecimal("30.00"));
        when(summary.getRecebimentosFiadoEletronicos()).thenReturn(new BigDecimal("20.00"));
        when(caixaService.fechar(eq(5), any())).thenReturn(closedRegister(owner));
        when(caixaService.resumo(5)).thenReturn(summary);
        when(caixaService.totaisPorForma(5)).thenReturn(List.of());
        CaixaDTO reportRegister = CaixaDTO.de(closedRegister(owner), summary, null, List.of());
        when(caixaService.relatorio(5)).thenReturn(new RelatorioCaixaDTO(
                reportRegister, null, 3, "Junior", List.of()));

        mvc.perform(patch("/caixas/5/fechar").header("Authorization", "Bearer token-junior@adega.com")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"valorContado\":100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recebimentosDinheiro").value(100.00))
                .andExpect(jsonPath("$.recebimentosEletronicos").value(40.00))
                .andExpect(jsonPath("$.recebimentosFiadoDinheiro").value(30.00))
                .andExpect(jsonPath("$.recebimentosFiadoEletronicos").value(20.00));
        mvc.perform(get("/caixas/5").header("Authorization", "Bearer token-junior@adega.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caixa.recebimentosFiadoDinheiro").value(30.00))
                .andExpect(jsonPath("$.caixa.recebimentosFiadoEletronicos").value(20.00));
    }
}
