package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.FuncionarioController;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.CaixaService;
import com.intera.adegaunderground.service.FuncionarioService;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** PATCH /funcionarios/me/senha (só autenticado) x PATCH /funcionarios/{id}/senha (usuarios_reset). */
@WebMvcTest(FuncionarioController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class PasswordRoutesTest {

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
    private FuncionarioService funcionarioService;
    @MockitoBean
    private CaixaService caixaService;

    private static final String TROCA = "{\"senhaAtual\":\"Antiga@123\",\"novaSenha\":\"Nova@1234\"}";
    private static final String RESET = "{\"novaSenha\":\"Temp@1234\"}";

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
    void ownPasswordNeedsOnlyLogin() throws Exception {
        String joao = loginAs("joao@adega.com");   // nenhuma permissão
        mvc.perform(patch("/funcionarios/me/senha").header("Authorization", joao)
                        .contentType(MediaType.APPLICATION_JSON).content(TROCA))
                .andExpect(status().isNoContent());
        // O usuário vem do token; "me" nunca vira id nem cai na redefinição administrativa.
        verify(funcionarioService).trocarPropriaSenha("joao@adega.com", "Antiga@123", "Nova@1234");
        verify(funcionarioService, never()).redefinirSenha(anyInt(), anyString(), anyString());
    }

    @Test
    void ownPasswordWithoutTokenIs401() throws Exception {
        mvc.perform(patch("/funcionarios/me/senha").contentType(MediaType.APPLICATION_JSON).content(TROCA))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(funcionarioService);
    }

    @Test
    void ownPasswordFollowsTheResetPolicyAndServiceErrors() throws Exception {
        String joao = loginAs("joao@adega.com");
        mvc.perform(patch("/funcionarios/me/senha").header("Authorization", joao)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"senhaAtual\":\"Antiga@123\",\"novaSenha\":\"fraca\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/funcionarios/me/senha").header("Authorization", joao)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"novaSenha\":\"Nova@1234\"}"))
                .andExpect(status().isBadRequest());
        verify(funcionarioService, never()).trocarPropriaSenha(any(), any(), any());

        doThrow(new IllegalArgumentException("Senha atual incorreta.")).when(funcionarioService)
                .trocarPropriaSenha("joao@adega.com", "Antiga@123", "Nova@1234");
        mvc.perform(patch("/funcionarios/me/senha").header("Authorization", joao)
                        .contentType(MediaType.APPLICATION_JSON).content(TROCA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Senha atual incorreta."));
    }

    @Test
    void resetByIdStillNeedsUsersReset() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        mvc.perform(patch("/funcionarios/5/senha").header("Authorization", joao)
                        .contentType(MediaType.APPLICATION_JSON).content(RESET))
                .andExpect(status().isForbidden());
        verifyNoInteractions(funcionarioService);

        String admin = loginAs("admin@adega.com", PermissaoCodigo.USUARIOS_RESET);
        mvc.perform(patch("/funcionarios/5/senha").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(RESET))
                .andExpect(status().isNoContent());
        verify(funcionarioService).redefinirSenha(5, "Temp@1234", "admin@adega.com");
    }
}
