package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.ClienteController;
import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.ClienteService;
import com.intera.adegaunderground.service.ExtratoFiadoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /clientes: permissões, cadastro sem saldo vindo da API, PUT sem mexer no saldo e exclusão protegida. */
@WebMvcTest(ClienteController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class ClientRoutesTest {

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
    private ClienteRepository clienteRepository;
    @MockitoBean
    private ExtratoFiadoService extratoFiadoService;
    @MockitoBean
    private ClienteService clienteService;

    private static final String NOVO = """
            {"nome":"Carlos","telefone":"11999999999","email":"carlos@email.com","compraFiado":true,
             "saldoDevedor":999.99}
            """;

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
        when(clienteRepository.save(any(Cliente.class))).thenAnswer(i -> {
            Cliente c = i.getArgument(0);
            if (c.getIdCliente() == null) {
                c.setIdCliente(42);
            }
            return c;
        });
    }

    @Test
    void createWithoutTokenIs401() throws Exception {
        mvc.perform(post("/clientes").contentType(MediaType.APPLICATION_JSON).content(NOVO))
                .andExpect(status().isUnauthorized());
        verify(clienteRepository, never()).save(any());
    }

    @Test
    void createWithoutSalePermissionIs403() throws Exception {
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.VENDAS_HISTORICO, PermissaoCodigo.VENDAS_CANCELAR);
        mvc.perform(post("/clientes").header("Authorization", viewer)
                        .contentType(MediaType.APPLICATION_JSON).content(NOVO))
                .andExpect(status().isForbidden());
        verify(clienteRepository, never()).save(any());
    }

    @Test
    void createIgnoresDebtFromTheBody() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        mvc.perform(post("/clientes").header("Authorization", joao)
                        .contentType(MediaType.APPLICATION_JSON).content(NOVO))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.idCliente").value(42))
                .andExpect(jsonPath("$.nome").value("Carlos"))
                .andExpect(jsonPath("$.telefone").value("11999999999"))
                .andExpect(jsonPath("$.email").value("carlos@email.com"))
                .andExpect(jsonPath("$.saldoDevedor").value(0))
                .andExpect(jsonPath("$.compraFiado").value(true));

        ArgumentCaptor<Cliente> saved = ArgumentCaptor.forClass(Cliente.class);
        verify(clienteRepository).save(saved.capture());
        assertEquals(0, BigDecimal.ZERO.compareTo(saved.getValue().getSaldoDevedor()));
    }

    @Test
    void createDefaultsAndValidation() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        mvc.perform(post("/clientes").header("Authorization", joao).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"Ana\",\"telefone\":\"11988887777\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.compraFiado").value(false))
                .andExpect(jsonPath("$.saldoDevedor").value(0));

        mvc.perform(post("/clientes").header("Authorization", joao).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idCliente\":1,\"nome\":\"Ana\",\"telefone\":\"11988887777\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/clientes").header("Authorization", joao).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\" \",\"telefone\":\"11988887777\",\"email\":\"invalido\"}"))
                .andExpect(status().isBadRequest());
        verify(clienteRepository, times(1)).save(any());
    }

    @Test
    void readAndUpdateNeedTheSalePermission() throws Exception {
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        mvc.perform(get("/clientes").header("Authorization", viewer)).andExpect(status().isForbidden());
        mvc.perform(get("/clientes/ordeneddivida").header("Authorization", viewer)).andExpect(status().isForbidden());
        mvc.perform(get("/clientes/nome/Carlos").header("Authorization", viewer)).andExpect(status().isForbidden());
        mvc.perform(put("/clientes/1").header("Authorization", viewer)
                        .contentType(MediaType.APPLICATION_JSON).content(NOVO))
                .andExpect(status().isForbidden());

        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(clienteRepository.findAll()).thenReturn(List.of());
        mvc.perform(get("/clientes").header("Authorization", joao)).andExpect(status().isOk());
        mvc.perform(get("/clientes")).andExpect(status().isUnauthorized());
    }

    @Test
    void updateDoesNotTouchDebtNorCreditFlag() throws Exception {
        Cliente existing = new Cliente();
        existing.setIdCliente(1);
        existing.setNome("Carlos");
        existing.setTelefone("11999999999");
        existing.setSaldoDevedor(new BigDecimal("70.00"));
        existing.setCompraFiado(false);
        when(clienteRepository.findById(1)).thenReturn(Optional.of(existing));
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);

        mvc.perform(put("/clientes/1").header("Authorization", joao).contentType(MediaType.APPLICATION_JSON).content("""
                        {"nome":"Carlos Souza","telefone":"11911112222","email":"c@email.com",
                         "saldoDevedor":-5,"compraFiado":true}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Carlos Souza"))
                .andExpect(jsonPath("$.saldoDevedor").value(70.00))
                .andExpect(jsonPath("$.compraFiado").value(false));
        assertEquals(new BigDecimal("70.00"), existing.getSaldoDevedor());
        assertFalse(existing.getCompraFiado());
    }

    @Test
    void deleteNeedsCancelPermission() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        mvc.perform(delete("/clientes/1").header("Authorization", joao)).andExpect(status().isForbidden());
        mvc.perform(delete("/clientes/1")).andExpect(status().isUnauthorized());
        verifyNoInteractions(clienteService);
    }

    @Test
    void deleteResults() throws Exception {
        String gerente = loginAs("gerente@adega.com", PermissaoCodigo.VENDAS_CANCELAR);
        when(clienteService.excluir(1)).thenReturn(true);
        mvc.perform(delete("/clientes/1").header("Authorization", gerente)).andExpect(status().isNoContent());

        when(clienteService.excluir(2)).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT,
                "Este cliente tem saldo devedor e não pode ser excluído. Quite o saldo antes."));
        mvc.perform(delete("/clientes/2").header("Authorization", gerente))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Este cliente tem saldo devedor e não pode ser excluído. Quite o saldo antes."));

        when(clienteService.excluir(3)).thenReturn(false);
        mvc.perform(delete("/clientes/3").header("Authorization", gerente)).andExpect(status().isNotFound());
    }
}
