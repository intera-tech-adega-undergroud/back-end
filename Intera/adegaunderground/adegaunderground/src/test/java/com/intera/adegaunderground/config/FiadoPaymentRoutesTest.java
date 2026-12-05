package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.FiadoController;
import com.intera.adegaunderground.dto.PagamentoFiadoDTO;
import com.intera.adegaunderground.dto.RecebimentoFiadoDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.CursorPaginationService;
import com.intera.adegaunderground.service.EventoService;
import com.intera.adegaunderground.service.RecebimentoFiadoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** D-T: POST /fiados/pagamento — permissão, contrato e códigos de erro. */
@WebMvcTest(FiadoController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class FiadoPaymentRoutesTest {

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
    private EventoService eventoService;
    @MockitoBean
    private CursorPaginationService pagination;
    @MockitoBean
    private RecebimentoFiadoService recebimentoFiadoService;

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

    private org.springframework.test.web.servlet.ResultActions pay(String auth, String body) throws Exception {
        var request = post("/fiados/pagamento").contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(auth == null ? request : request.header("Authorization", auth));
    }

    @Test
    void paymentNeedsTheSalePermission() throws Exception {
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.VENDAS_HISTORICO, PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        String body = "{\"idCliente\":1,\"valorPagamento\":10,\"formaPagamento\":\"PIX\"}";
        pay(viewer, body).andExpect(status().isForbidden());
        pay(null, body).andExpect(status().isUnauthorized());
        verifyNoInteractions(recebimentoFiadoService);
    }

    @Test
    void paymentIsCreatedWithTheReceiptAndTheNewBalance() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(recebimentoFiadoService.registrar(any())).thenReturn(new RecebimentoFiadoDTO(500, 1, "Carlos",
                new BigDecimal("30.50"), "DINHEIRO", "Dinheiro", 7, 4, "João Victor", "pagou parte",
                LocalDateTime.of(2026, 12, 5, 18, 0), new BigDecimal("100.00"), new BigDecimal("69.50")));

        pay(joao, "{\"idCliente\":1,\"valorPagamento\":30.50,\"formaPagamento\":\"Dinheiro\","
                + "\"idCaixa\":7,\"observacao\":\"pagou parte\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.idRecebimento").value(500))
                .andExpect(jsonPath("$.idCliente").value(1))
                .andExpect(jsonPath("$.cliente").value("Carlos"))
                .andExpect(jsonPath("$.valor").value(30.50))
                .andExpect(jsonPath("$.formaPagamento").value("DINHEIRO"))
                .andExpect(jsonPath("$.formaPagamentoDescricao").value("Dinheiro"))
                .andExpect(jsonPath("$.idCaixa").value(7))
                .andExpect(jsonPath("$.idFuncionario").value(4))
                .andExpect(jsonPath("$.funcionario").value("João Victor"))
                .andExpect(jsonPath("$.observacao").value("pagou parte"))
                .andExpect(jsonPath("$.dataHora").value("2026-12-05T18:00:00"))
                .andExpect(jsonPath("$.saldoAnterior").value(100.00))
                .andExpect(jsonPath("$.saldoDevedor").value(69.50));
        verify(recebimentoFiadoService).registrar(new PagamentoFiadoDTO(1, new BigDecimal("30.50"), "Dinheiro", 7,
                "pagou parte"));
    }

    @Test
    void theOldBodyWithoutRegisterAndNoteStillWorks() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(recebimentoFiadoService.registrar(any())).thenReturn(new RecebimentoFiadoDTO(500, 1, "Carlos",
                BigDecimal.TEN, "PIX", "Pix", 7, 4, "João Victor", null, LocalDateTime.now(), BigDecimal.TEN,
                BigDecimal.ZERO));

        pay(joao, "{\"idCliente\":1,\"valorPagamento\":10,\"formaPagamento\":\"Pix\"}")
                .andExpect(status().isCreated());
        verify(recebimentoFiadoService).registrar(new PagamentoFiadoDTO(1, new BigDecimal("10"), "Pix", null, null));
    }

    @Test
    void invalidBodiesAreRejected() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        for (String body : new String[]{
                "{}",
                "{\"valorPagamento\":10,\"formaPagamento\":\"PIX\"}",
                "{\"idCliente\":1,\"valorPagamento\":0,\"formaPagamento\":\"PIX\"}",
                "{\"idCliente\":1,\"valorPagamento\":-1,\"formaPagamento\":\"PIX\"}",
                "{\"idCliente\":1,\"valorPagamento\":1.234,\"formaPagamento\":\"PIX\"}",
                "{\"idCliente\":1,\"valorPagamento\":10,\"formaPagamento\":\" \"}",
                "{\"idCliente\":1,\"valorPagamento\":10,\"formaPagamento\":\"PIX\",\"idCaixa\":0}",
                "{\"idCliente\":1,\"valorPagamento\":10,\"formaPagamento\":\"PIX\",\"observacao\":\""
                        + "a".repeat(256) + "\"}"}) {
            pay(joao, body).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(recebimentoFiadoService);
    }

    @Test
    void serviceErrorsKeepTheirStatus() throws Exception {
        String joao = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        String body = "{\"idCliente\":1,\"valorPagamento\":10,\"formaPagamento\":\"PIX\"}";

        when(recebimentoFiadoService.registrar(any()))
                .thenThrow(new IllegalArgumentException("Valor de pagamento maior que a dívida"))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Você não tem caixa aberto."))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "só o seu próprio caixa"))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Cliente não encontrado"));
        pay(joao, body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Valor de pagamento maior que a dívida"));
        pay(joao, body).andExpect(status().isConflict());
        pay(joao, body).andExpect(status().isForbidden());
        pay(joao, body).andExpect(status().isNotFound());
    }

    // ---- D-W ----

    @Test
    void cancellingAReceiptNeedsTheCancelPermission() throws Exception {
        String seller = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.CAIXA_ABRIR_FECHAR);
        mvc.perform(post("/fiados/recebimentos/500/cancelamento").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"errado\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/fiados/recebimentos/500/cancelamento")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"errado\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(recebimentoFiadoService);
    }

    @Test
    void cancellingAReceiptReturnsItCancelledWithTheNewBalance() throws Exception {
        String manager = loginAs("junior@adega.com", PermissaoCodigo.VENDAS_CANCELAR);
        when(recebimentoFiadoService.cancelar(eq(500), any())).thenReturn(new RecebimentoFiadoDTO(500, 1, "Carlos",
                new BigDecimal("30.00"), "DINHEIRO", "Dinheiro", 7, 4, "João Victor", null,
                LocalDateTime.of(2026, 12, 5, 18, 0), new BigDecimal("70.00"), new BigDecimal("100.00"), "CANCELADA",
                LocalDateTime.of(2026, 12, 5, 19, 0), 3, "Junior", "valor errado"));

        mvc.perform(post("/fiados/recebimentos/500/cancelamento").header("Authorization", manager)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"valor errado\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idRecebimento").value(500))
                .andExpect(jsonPath("$.status").value("CANCELADA"))
                .andExpect(jsonPath("$.canceladoEm").value("2026-12-05T19:00:00"))
                .andExpect(jsonPath("$.idFuncionarioCancelamento").value(3))
                .andExpect(jsonPath("$.funcionarioCancelamento").value("Junior"))
                .andExpect(jsonPath("$.motivoCancelamento").value("valor errado"))
                .andExpect(jsonPath("$.saldoAnterior").value(70.00))
                .andExpect(jsonPath("$.saldoDevedor").value(100.00));
        verify(recebimentoFiadoService).cancelar(500,
                new com.intera.adegaunderground.dto.CancelarRecebimentoDTO("valor errado"));
    }

    @Test
    void invalidCancellationsAreRejected() throws Exception {
        String manager = loginAs("junior@adega.com", PermissaoCodigo.VENDAS_CANCELAR);
        for (String body : new String[]{"{}", "{\"motivo\":\"  \"}",
                "{\"motivo\":\"" + "a".repeat(256) + "\"}"}) {
            mvc.perform(post("/fiados/recebimentos/500/cancelamento").header("Authorization", manager)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(recebimentoFiadoService);

        when(recebimentoFiadoService.cancelar(eq(500), any()))
                .thenThrow(new IllegalArgumentException("não é um recebimento"))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "já foi cancelado"))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Recebimento não encontrado"));
        String ok = "{\"motivo\":\"x\"}";
        mvc.perform(post("/fiados/recebimentos/500/cancelamento").header("Authorization", manager)
                .contentType(MediaType.APPLICATION_JSON).content(ok)).andExpect(status().isBadRequest());
        mvc.perform(post("/fiados/recebimentos/500/cancelamento").header("Authorization", manager)
                .contentType(MediaType.APPLICATION_JSON).content(ok)).andExpect(status().isConflict());
        mvc.perform(post("/fiados/recebimentos/500/cancelamento").header("Authorization", manager)
                .contentType(MediaType.APPLICATION_JSON).content(ok)).andExpect(status().isNotFound());
    }
}
