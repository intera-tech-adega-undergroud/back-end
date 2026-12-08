package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.PerdasEstoqueController;
import com.intera.adegaunderground.dto.ResumoPerdasDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.ResumoPerdasService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /estoque/perdas/resumo: permissão estoque_historico, contrato JSON e datas. */
@WebMvcTest(PerdasEstoqueController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class LossSummaryRoutesTest {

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
    private ResumoPerdasService resumoPerdasService;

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

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
    }

    @Test
    void needsTheHistoryPermission() throws Exception {
        String loss = loginAs("perdas@adega.com", PermissaoCodigo.ESTOQUE_PERDAS, PermissaoCodigo.ESTOQUE_VER);
        mvc.perform(get("/estoque/perdas/resumo").header("Authorization", loss))
                .andExpect(status().isForbidden());
        mvc.perform(get("/estoque/perdas/resumo"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(resumoPerdasService);
    }

    @Test
    void returnsTheSummaryContract() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_HISTORICO);
        when(resumoPerdasService.resumo(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7))).thenReturn(
                new ResumoPerdasDTO(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), new BigDecimal("33.75"),
                        10, 6, List.of(new ResumoPerdasDTO.PorTipo("PERDA", new BigDecimal("31.25"), 7, 5),
                        new ResumoPerdasDTO.PorTipo("AMOSTRA", new BigDecimal("2.50"), 3, 1))));

        mvc.perform(get("/estoque/perdas/resumo").header("Authorization", junior)
                        .param("dataInicio", "2026-12-01").param("dataFim", "2026-12-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataInicio").value("2026-12-01"))
                .andExpect(jsonPath("$.dataFim").value("2026-12-07"))
                .andExpect(jsonPath("$.total").value(33.75))
                .andExpect(jsonPath("$.registros").value(10))
                .andExpect(jsonPath("$.registrosComCusto").value(6))
                .andExpect(jsonPath("$.porTipo[0].tipo").value("PERDA"))
                .andExpect(jsonPath("$.porTipo[0].total").value(31.25))
                .andExpect(jsonPath("$.porTipo[0].registros").value(7))
                .andExpect(jsonPath("$.porTipo[0].registrosComCusto").value(5))
                .andExpect(jsonPath("$.porTipo[1].tipo").value("AMOSTRA"))
                .andExpect(jsonPath("$.porTipo[1].total").value(2.50));
    }

    @Test
    void invalidDatesAreBadRequests() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_HISTORICO);
        mvc.perform(get("/estoque/perdas/resumo").header("Authorization", junior).param("dataInicio", "01/12/2026"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(resumoPerdasService);

        when(resumoPerdasService.resumo(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 1)))
                .thenThrow(new IllegalArgumentException("A data inicial não pode ser depois da data final."));
        mvc.perform(get("/estoque/perdas/resumo").header("Authorization", junior)
                        .param("dataInicio", "2026-12-07").param("dataFim", "2026-12-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("data inicial")));
    }
}
