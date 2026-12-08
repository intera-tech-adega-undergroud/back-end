package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.DrinkController;
import com.intera.adegaunderground.dto.BaixaDrinkDTO;
import com.intera.adegaunderground.dto.BaixaDrinkRequestDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.TipoSaidaVolume;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.BaixaDeDrinkService;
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

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Etapa 5: POST /drinks/{id}/baixas (perda/amostra de drink pronto): permissão, contrato JSON e códigos de erro. */
@WebMvcTest(DrinkController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class DrinkRoutesTest {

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
    private BaixaDeDrinkService baixaDeDrinkService;

    private static final String BODY = "{\"tipo\":\"PERDA\",\"quantidade\":2,\"motivo\":\"Copo caiu\"}";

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
    void needsTheLossPermission() throws Exception {
        String adjust = loginAs("ajuste@adega.com", PermissaoCodigo.ESTOQUE_AJUSTE, PermissaoCodigo.ESTOQUE_VER,
                PermissaoCodigo.PRODUTOS_CRIAR);
        mvc.perform(post("/drinks/11/baixas").header("Authorization", adjust)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mvc.perform(post("/drinks/11/baixas").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(baixaDeDrinkService);
    }

    @Test
    void lossIsCreatedWithTheIngredients() throws Exception {
        String loss = loginAs("perdas@adega.com", PermissaoCodigo.ESTOQUE_PERDAS);
        when(baixaDeDrinkService.registrar(eq(11), any())).thenReturn(new BaixaDrinkDTO(
                new BaixaDrinkDTO.ProdutoRef(11, "Copão"), "PERDA", 2, "Copo caiu",
                new BaixaDrinkDTO.Responsavel("João Victor"), LocalDateTime.of(2026, 12, 7, 15, 0),
                List.of(new BaixaDrinkDTO.Ingrediente(new BaixaDrinkDTO.ProdutoRef(4, "Vodka"), "ML", 80, null, null),
                        new BaixaDrinkDTO.Ingrediente(new BaixaDrinkDTO.ProdutoRef(9, "Gelo"), "UNIDADES", 2, 10, 8))));

        mvc.perform(post("/drinks/11/baixas").header("Authorization", loss)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.drink.idProduto").value(11))
                .andExpect(jsonPath("$.drink.nome").value("Copão"))
                .andExpect(jsonPath("$.tipo").value("PERDA"))
                .andExpect(jsonPath("$.quantidade").value(2))
                .andExpect(jsonPath("$.motivo").value("Copo caiu"))
                .andExpect(jsonPath("$.responsavel.nome").value("João Victor"))
                .andExpect(jsonPath("$.criadoEm").value("2026-12-07T15:00:00"))
                .andExpect(jsonPath("$.ingredientes[0].produto.idProduto").value(4))
                .andExpect(jsonPath("$.ingredientes[0].produto.nome").value("Vodka"))
                .andExpect(jsonPath("$.ingredientes[0].medida").value("ML"))
                .andExpect(jsonPath("$.ingredientes[0].quantidade").value(80))
                .andExpect(jsonPath("$.ingredientes[0].saldoAnterior").value(nullValue()))
                .andExpect(jsonPath("$.ingredientes[0].saldoPosterior").value(nullValue()))
                .andExpect(jsonPath("$.ingredientes[1].medida").value("UNIDADES"))
                .andExpect(jsonPath("$.ingredientes[1].quantidade").value(2))
                .andExpect(jsonPath("$.ingredientes[1].saldoAnterior").value(10))
                .andExpect(jsonPath("$.ingredientes[1].saldoPosterior").value(8));
        verify(baixaDeDrinkService).registrar(11, new BaixaDrinkRequestDTO(TipoSaidaVolume.PERDA, 2, "Copo caiu"));
    }

    @Test
    void invalidBodiesAreRejectedBeforeTheService() throws Exception {
        String loss = loginAs("perdas@adega.com", PermissaoCodigo.ESTOQUE_PERDAS);
        for (String body : new String[]{
                "{\"tipo\":\"AJUSTE\",\"quantidade\":1,\"motivo\":\"x\"}",
                "{\"tipo\":\"VENDA\",\"quantidade\":1,\"motivo\":\"x\"}",
                "{\"quantidade\":1,\"motivo\":\"x\"}",
                "{\"tipo\":\"PERDA\",\"motivo\":\"x\"}",
                "{\"tipo\":\"PERDA\",\"quantidade\":0,\"motivo\":\"x\"}",
                "{\"tipo\":\"PERDA\",\"quantidade\":-1,\"motivo\":\"x\"}",
                "{\"tipo\":\"PERDA\",\"quantidade\":1}",
                "{\"tipo\":\"PERDA\",\"quantidade\":1,\"motivo\":\"  \"}",
                "{\"tipo\":\"PERDA\",\"quantidade\":1,\"motivo\":\"" + "a".repeat(256) + "\"}"}) {
            mvc.perform(post("/drinks/11/baixas").header("Authorization", loss)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(baixaDeDrinkService);

        // 255 caracteres passam.
        mvc.perform(post("/drinks/11/baixas").header("Authorization", loss).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"AMOSTRA\",\"quantidade\":1,\"motivo\":\"" + "a".repeat(255) + "\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void serviceErrorsKeepTheirStatusAndMessage() throws Exception {
        String loss = loginAs("perdas@adega.com", PermissaoCodigo.ESTOQUE_PERDAS);

        when(baixaDeDrinkService.registrar(eq(11), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Falta \"Gelo\" (id 9): faltam 1"));
        mvc.perform(post("/drinks/11/baixas").header("Authorization", loss)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict());

        when(baixaDeDrinkService.registrar(eq(4), any()))
                .thenThrow(new IllegalArgumentException("O produto \"Vodka\" (id 4) não é um DRINK."));
        mvc.perform(post("/drinks/4/baixas").header("Authorization", loss)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("não é um DRINK")));

        when(baixaDeDrinkService.registrar(eq(99), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado."));
        mvc.perform(post("/drinks/99/baixas").header("Authorization", loss)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound());
    }
}
