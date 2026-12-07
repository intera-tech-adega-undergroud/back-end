package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.ClienteController;
import com.intera.adegaunderground.dto.ExtratoFiadoDTO;
import com.intera.adegaunderground.dto.ResponsavelDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.ClienteService;
import com.intera.adegaunderground.service.ExtratoFiadoService;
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

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** D-U: GET /clientes/{id}/fiado — permissão, contrato e erros. */
@WebMvcTest(ClienteController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class FiadoStatementRoutesTest {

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
    void statementNeedsTheSalePermission() throws Exception {
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.VENDAS_HISTORICO, PermissaoCodigo.VENDAS_CANCELAR);
        mvc.perform(get("/clientes/1/fiado").header("Authorization", viewer)).andExpect(status().isForbidden());
        mvc.perform(get("/clientes/1/fiado")).andExpect(status().isUnauthorized());
        verifyNoInteractions(extratoFiadoService);
    }

    @Test
    void statementReturnsTheContractFields() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(extratoFiadoService.extrato(1, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5)))
                .thenReturn(new ExtratoFiadoDTO(1, "Carlos", new BigDecimal("70.00"), LocalDate.of(2026, 12, 1),
                        LocalDate.of(2026, 12, 5), BigDecimal.ZERO, List.of(
                        new ExtratoFiadoDTO.Linha("RECEBIMENTO", 13, null, LocalDateTime.of(2026, 12, 3, 10, 0),
                                "CONCLUIDA", new BigDecimal("30.00"), new BigDecimal("-30.00"),
                                new BigDecimal("70.00"), "Pix", 7, new ResponsavelDTO(4, "João Victor"),
                                "pagou parte", null, null),
                        new ExtratoFiadoDTO.Linha("VENDA", 11, null, LocalDateTime.of(2026, 12, 1, 10, 0),
                                "CONCLUIDA", new BigDecimal("100.00"), new BigDecimal("100.00"),
                                new BigDecimal("100.00"), "DINHEIRO + FIADO", 7, new ResponsavelDTO(4, "João Victor"),
                                null, null, null))));

        mvc.perform(get("/clientes/1/fiado").header("Authorization", joao)
                        .param("dataInicio", "2026-12-01").param("dataFim", "2026-12-05"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idCliente").value(1))
                .andExpect(jsonPath("$.cliente").value("Carlos"))
                .andExpect(jsonPath("$.saldoAtual").value(70.00))
                .andExpect(jsonPath("$.saldoInicioPeriodo").value(0))
                .andExpect(jsonPath("$.dataInicio").value("2026-12-01"))
                .andExpect(jsonPath("$.linhas[0].tipo").value("RECEBIMENTO"))
                .andExpect(jsonPath("$.linhas[0].idEvento").value(13))
                .andExpect(jsonPath("$.linhas[0].idDevolucao").value(nullValue()))
                .andExpect(jsonPath("$.linhas[0].dataHora").value("2026-12-03T10:00:00"))
                .andExpect(jsonPath("$.linhas[0].status").value("CONCLUIDA"))
                .andExpect(jsonPath("$.linhas[0].valor").value(30.00))
                .andExpect(jsonPath("$.linhas[0].efeito").value(-30.00))
                .andExpect(jsonPath("$.linhas[0].saldoApos").value(70.00))
                .andExpect(jsonPath("$.linhas[0].formaPagamento").value("Pix"))
                .andExpect(jsonPath("$.linhas[0].idCaixa").value(7))
                .andExpect(jsonPath("$.linhas[0].funcionario.nome").value("João Victor"))
                .andExpect(jsonPath("$.linhas[0].descricao").value("pagou parte"))
                .andExpect(jsonPath("$.linhas[1].tipo").value("VENDA"))
                .andExpect(jsonPath("$.linhas[1].saldoApos").value(100.00));
    }

    @Test
    void statementWithoutDatesAndErrors() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(extratoFiadoService.extrato(1, null, null)).thenReturn(new ExtratoFiadoDTO(1, "Carlos", BigDecimal.ZERO,
                null, null, BigDecimal.ZERO, List.of()));
        mvc.perform(get("/clientes/1/fiado").header("Authorization", joao))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linhas").isEmpty());

        mvc.perform(get("/clientes/1/fiado").header("Authorization", joao).param("dataInicio", "01/12/2026"))
                .andExpect(status().isBadRequest());
        when(extratoFiadoService.extrato(eq(99), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Cliente não encontrado"));
        mvc.perform(get("/clientes/99/fiado").header("Authorization", joao)).andExpect(status().isNotFound());
        when(extratoFiadoService.extrato(eq(1), eq(LocalDate.of(2026, 12, 5)), any()))
                .thenThrow(new IllegalArgumentException("A data inicial não pode ser depois da data final."));
        mvc.perform(get("/clientes/1/fiado").header("Authorization", joao)
                        .param("dataInicio", "2026-12-05").param("dataFim", "2026-12-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void otherClientRoutesNowNeedTheSalePermission() throws Exception {
        // GET /clientes/** passou a pedir vendas_registrar, a mesma do extrato.
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        mvc.perform(get("/clientes/1").header("Authorization", viewer)).andExpect(status().isForbidden());
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(clienteRepository.findById(1)).thenReturn(Optional.empty());
        mvc.perform(get("/clientes/1").header("Authorization", joao)).andExpect(status().isNotFound());
    }
}
