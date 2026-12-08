package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.FuncionarioController;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PerfilAcesso;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.PermissaoRepository;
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

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contratos que o front da main usa em /funcionarios, atendidos pelo nosso FuncionarioService (real, com
 * repositórios simulados): PATCH /{id}/status delega para desativar/reativar com todas as guardas,
 * GET /{id} devolve FuncionarioDetalheDTO e o PUT aceita sobrenome (e ignora e-mail).
 */
@WebMvcTest(FuncionarioController.class)
@Import({SecurityConfig.class, JwtFilter.class, FuncionarioService.class})
class EmployeeMainContractRoutesTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private FilterChainProxy securityFilterChain;

    private MockMvc mvc;

    @MockitoBean
    private TokenService tokenService;
    @MockitoBean
    private FuncionarioRepository repo;
    @MockitoBean
    private PermissaoRepository permissoes;
    @MockitoBean
    private CaixaService caixaService;

    private Funcionario admin;
    private Funcionario seller;
    private Funcionario otherAdmin;

    private static final String ADMIN = "Bearer token-admin@adega.com";

    private static Permissao permission(String code) {
        Permissao p = new Permissao();
        p.setPermissao(code);
        return p;
    }

    private Funcionario employee(int id, String email, String nome, Collection<String> codes) {
        Funcionario f = new Funcionario();
        f.setIdFuncionario(id);
        f.setEmail(email);
        f.setNomeUsuario(nome);
        f.setCelular("11999990000");
        f.setPermissoes(codes.stream().map(EmployeeMainContractRoutesTest::permission)
                .collect(Collectors.toCollection(HashSet::new)));
        when(tokenService.validarToken("token-" + email)).thenReturn(email);
        when(repo.findByEmail(email)).thenReturn(Optional.of(f));
        when(repo.findDetalhadoById(id)).thenReturn(Optional.of(f));
        return f;
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        admin = employee(1, "admin@adega.com", "Junior Silva", PermissaoCodigo.TODAS);
        seller = employee(2, "vendedor@adega.com", "Joao Victor Souza", PerfilAcesso.VENDEDOR.getPermissoes());
        otherAdmin = employee(3, "socio@adega.com", "Socio", PermissaoCodigo.TODAS);
        when(repo.saveAndFlush(any(Funcionario.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.contarAtivosComPermissao(PermissaoCodigo.USUARIOS_EDITAR)).thenReturn(2L);
        when(permissoes.findByPermissaoIn(anyCollection())).thenAnswer(i -> i.<Collection<String>>getArgument(0)
                .stream().map(EmployeeMainContractRoutesTest::permission).toList());
    }

    private org.springframework.test.web.servlet.ResultActions changeStatus(int id, String body, String auth) throws Exception {
        return mvc.perform(patch("/funcionarios/" + id + "/status").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // ---------- PATCH /funcionarios/{id}/status ----------

    @Test
    void statusFalseDeactivatesAndAnswersTheDetailFormat() throws Exception {
        changeStatus(2, "{\"ativo\":false}", ADMIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.ativo").value(false))
                .andExpect(jsonPath("$.nome").value("Joao"))
                .andExpect(jsonPath("$.sobrenome").value("Victor Souza"))
                .andExpect(jsonPath("$.nomeCompleto").value("Joao Victor Souza"));

        assertEquals(Boolean.FALSE, seller.getAtivo());
        assertNotNull(seller.getDesativadoEm());
        verify(repo).saveAndFlush(seller);
    }

    @Test
    void statusTrueReactivates() throws Exception {
        seller.setAtivo(false);
        seller.setDesativadoEm(LocalDateTime.now());

        changeStatus(2, "{\"ativo\":true}", ADMIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ativo").value(true));

        assertEquals(Boolean.TRUE, seller.getAtivo());
        assertNull(seller.getDesativadoEm());
    }

    @Test
    void statusCannotDeactivateYourself() throws Exception {
        changeStatus(1, "{\"ativo\":false}", ADMIN).andExpect(status().isConflict());

        assertNotEquals(Boolean.FALSE, admin.getAtivo());
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void statusCannotDeactivateTheLastUserManager() throws Exception {
        when(repo.contarAtivosComPermissao(PermissaoCodigo.USUARIOS_EDITAR)).thenReturn(1L);

        changeStatus(3, "{\"ativo\":false}", ADMIN)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("ao menos um usuário ativo")));

        assertNotEquals(Boolean.FALSE, otherAdmin.getAtivo());
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void statusKeepsTheManageableTargetGuard() throws Exception {
        // Usuário com usuarios_desativar, mas sem as permissões do alvo administrador.
        employee(4, "gerente@adega.com", "Gerente",
                List.of(PermissaoCodigo.USUARIOS_VER, PermissaoCodigo.USUARIOS_DESATIVAR));

        changeStatus(1, "{\"ativo\":false}", "Bearer token-gerente@adega.com").andExpect(status().isForbidden());
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void statusNeedsTheDeactivatePermissionAndTheField() throws Exception {
        changeStatus(1, "{\"ativo\":false}", "Bearer token-vendedor@adega.com").andExpect(status().isForbidden());
        changeStatus(2, "{}", ADMIN).andExpect(status().isBadRequest());
        mvc.perform(patch("/funcionarios/2/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ativo\":false}"))
                .andExpect(status().isUnauthorized());
        verify(repo, never()).saveAndFlush(any());
    }

    // ---------- GET /funcionarios/{id} ----------

    @Test
    void getByIdReturnsTheDetailFormat() throws Exception {
        mvc.perform(get("/funcionarios/2").header("Authorization", ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.nome").value("Joao"))
                .andExpect(jsonPath("$.sobrenome").value("Victor Souza"))
                .andExpect(jsonPath("$.nomeCompleto").value("Joao Victor Souza"))
                .andExpect(jsonPath("$.email").value("vendedor@adega.com"))
                .andExpect(jsonPath("$.celular").value("11999990000"))
                .andExpect(jsonPath("$.ativo").value(true))
                .andExpect(jsonPath("$.permissoes").isArray())
                .andExpect(jsonPath("$.senhaCripto").doesNotExist());
    }

    @Test
    void getByIdUnknownIs404AndFixedRoutesStillWin() throws Exception {
        when(repo.findDetalhadoById(99)).thenReturn(Optional.empty());
        mvc.perform(get("/funcionarios/99").header("Authorization", ADMIN)).andExpect(status().isNotFound());

        when(caixaService.listarResponsaveis()).thenReturn(List.of());
        mvc.perform(get("/funcionarios/responsaveis").header("Authorization", ADMIN)).andExpect(status().isOk());
        verify(caixaService).listarResponsaveis();
        mvc.perform(get("/funcionarios/perfis").header("Authorization", ADMIN)).andExpect(status().isOk());
    }

    @Test
    void getByIdNeedsUsersView() throws Exception {
        employee(5, "caixa@adega.com", "Caixa", List.of(PermissaoCodigo.VENDAS_REGISTRAR));
        mvc.perform(get("/funcionarios/2").header("Authorization", "Bearer token-caixa@adega.com"))
                .andExpect(status().isForbidden());
    }

    // ---------- PUT /funcionarios/{id} com sobrenome ----------

    private org.springframework.test.web.servlet.ResultActions edit(String body) throws Exception {
        return mvc.perform(put("/funcionarios/2").header("Authorization", ADMIN)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void putWithSurnameJoinsTheNameAndIgnoresTheEmail() throws Exception {
        edit("{\"nome\":\" Joao \",\"sobrenome\":\" Victor \",\"email\":\"outro@adega.com\","
                + "\"celular\":\"(11) 98888-7777\",\"permissoes\":[\"" + PermissaoCodigo.VENDAS_REGISTRAR + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Joao Victor"))
                .andExpect(jsonPath("$.email").value("vendedor@adega.com"));

        assertEquals("Joao Victor", seller.getNomeUsuario());
        assertEquals("vendedor@adega.com", seller.getEmail());
        assertEquals("11988887777", seller.getCelular());
    }

    @Test
    void putWithoutSurnameKeepsTheOriginalBehaviour() throws Exception {
        edit("{\"nome\":\"Joao\",\"celular\":\"11988887777\",\"permissoes\":[\""
                + PermissaoCodigo.VENDAS_REGISTRAR + "\"]}")
                .andExpect(status().isOk());
        assertEquals("Joao", seller.getNomeUsuario());

        edit("{\"nome\":\"Joao\",\"sobrenome\":\"  \",\"celular\":\"11988887777\",\"permissoes\":[\""
                + PermissaoCodigo.VENDAS_REGISTRAR + "\"]}")
                .andExpect(status().isOk());
        assertEquals("Joao", seller.getNomeUsuario());
    }

    @Test
    void putRejectsANameThatDoesNotFitTheColumn() throws Exception {
        String nome = "J".repeat(30);
        String sobrenome = "V".repeat(20);   // 30 + 1 + 20 = 51 > 45

        edit("{\"nome\":\"" + nome + "\",\"sobrenome\":\"" + sobrenome + "\",\"celular\":\"11988887777\","
                + "\"permissoes\":[\"" + PermissaoCodigo.VENDAS_REGISTRAR + "\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("45 caracteres")));

        assertEquals("Joao Victor Souza", seller.getNomeUsuario());
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void putRejectsASurnameOverSixty() throws Exception {
        edit("{\"nome\":\"Joao\",\"sobrenome\":\"" + "V".repeat(61) + "\",\"celular\":\"11988887777\","
                + "\"permissoes\":[\"" + PermissaoCodigo.VENDAS_REGISTRAR + "\"]}")
                .andExpect(status().isBadRequest());
        verify(repo, never()).saveAndFlush(any());
    }
}
