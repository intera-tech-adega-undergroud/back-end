package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.PromocaoController;
import com.intera.adegaunderground.dto.PrecoPromocionalDTO;
import com.intera.adegaunderground.dto.PromocaoDTO;
import com.intera.adegaunderground.dto.PromocaoRequestDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.PromocaoService;
import org.springframework.http.MediaType;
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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Promoções (item 16): permissões, contrato e erros das rotas. */
@WebMvcTest(PromocaoController.class)
@Import({SecurityConfig.class, JwtFilter.class})
class PromotionRoutesTest {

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
    private PromocaoService promocaoService;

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

    private static final String BODY = """
            {"nome":"Semana da cerveja","alvo":"PRODUTO","idProduto":7,"tipoBeneficio":"PERCENTUAL","valor":10,
             "inicioVigencia":"2026-12-05T00:00:00","fimVigencia":"2026-12-12T00:00:00"}
            """;

    private static PromocaoDTO dto() {
        return new PromocaoDTO(40, "Semana da cerveja", "PRODUTO", 7, "Cerveja", null, null, "PERCENTUAL",
                new BigDecimal("10.00"), LocalDateTime.of(2026, 12, 5, 0, 0), LocalDateTime.of(2026, 12, 12, 0, 0),
                true, true, 3, "Junior", LocalDateTime.of(2026, 12, 5, 9, 30));
    }

    @Test
    void readingNeedsProductsViewAndWritingNeedsProductsPrice() throws Exception {
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.PRODUTOS_VER, PermissaoCodigo.VENDAS_REGISTRAR);
        String seller = loginAs("vendedor@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);

        mvc.perform(get("/promocoes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/promocoes").header("Authorization", seller)).andExpect(status().isForbidden());
        mvc.perform(get("/promocoes/vigentes").header("Authorization", seller)).andExpect(status().isForbidden());
        mvc.perform(get("/promocoes").header("Authorization", viewer)).andExpect(status().isOk());
        mvc.perform(get("/promocoes/vigentes").header("Authorization", viewer)).andExpect(status().isOk());

        mvc.perform(post("/promocoes").header("Authorization", viewer)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
        mvc.perform(put("/promocoes/40").header("Authorization", viewer)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
        mvc.perform(patch("/promocoes/40/ativo").header("Authorization", viewer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ativo\":false}")).andExpect(status().isForbidden());
        mvc.perform(post("/promocoes").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verify(promocaoService, never()).criar(any());
        verify(promocaoService, never()).alterarAtivo(any(), anyBoolean());
    }

    @Test
    void createUpdateAndToggleReturnTheContract() throws Exception {
        String manager = loginAs("junior@adega.com", PermissaoCodigo.PRODUTOS_PRECO);
        when(promocaoService.criar(any())).thenReturn(dto());
        when(promocaoService.atualizar(eq(40), any())).thenReturn(dto());
        when(promocaoService.alterarAtivo(40, false)).thenReturn(dto());

        mvc.perform(post("/promocoes").header("Authorization", manager)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(40))
                .andExpect(jsonPath("$.nome").value("Semana da cerveja"))
                .andExpect(jsonPath("$.alvo").value("PRODUTO"))
                .andExpect(jsonPath("$.idProduto").value(7))
                .andExpect(jsonPath("$.produto").value("Cerveja"))
                .andExpect(jsonPath("$.idCategoria").value(nullValue()))
                .andExpect(jsonPath("$.tipoBeneficio").value("PERCENTUAL"))
                .andExpect(jsonPath("$.valor").value(10.00))
                .andExpect(jsonPath("$.inicioVigencia").value("2026-12-05T00:00:00"))
                .andExpect(jsonPath("$.fimVigencia").value("2026-12-12T00:00:00"))
                .andExpect(jsonPath("$.ativo").value(true))
                .andExpect(jsonPath("$.vigente").value(true))
                .andExpect(jsonPath("$.idCriador").value(3))
                .andExpect(jsonPath("$.criador").value("Junior"));
        verify(promocaoService).criar(new PromocaoRequestDTO("Semana da cerveja", "PRODUTO", 7, null, "PERCENTUAL",
                new BigDecimal("10"), LocalDateTime.of(2026, 12, 5, 0, 0), LocalDateTime.of(2026, 12, 12, 0, 0)));

        mvc.perform(put("/promocoes/40").header("Authorization", manager)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isOk());
        mvc.perform(patch("/promocoes/40/ativo").header("Authorization", manager)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ativo\":false}"))
                .andExpect(status().isOk());
        verify(promocaoService).alterarAtivo(40, false);
    }

    @Test
    void invalidBodiesAndServiceErrorsKeepTheirStatus() throws Exception {
        String manager = loginAs("junior@adega.com", PermissaoCodigo.PRODUTOS_PRECO);
        for (String body : new String[]{"{}", BODY.replace("\"Semana da cerveja\"", "\" \""),
                BODY.replace("\"valor\":10", "\"valor\":0"), BODY.replace("\"valor\":10", "\"valor\":1.234"),
                BODY.replace(",\"fimVigencia\":\"2026-12-12T00:00:00\"", ""),
                BODY.replace("\"idProduto\":7", "\"idProduto\":-1"),
                BODY.replace("Semana da cerveja", "x".repeat(101))}) {
            mvc.perform(post("/promocoes").header("Authorization", manager)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        mvc.perform(patch("/promocoes/40/ativo").header("Authorization", manager)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        verifyNoInteractions(promocaoService);

        when(promocaoService.criar(any()))
                .thenThrow(new IllegalArgumentException("O fim da vigência precisa ser depois do início."))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado"))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "O produto 7 está inativo"));
        mvc.perform(post("/promocoes").header("Authorization", manager)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isBadRequest());
        mvc.perform(post("/promocoes").header("Authorization", manager)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isNotFound());
        mvc.perform(post("/promocoes").header("Authorization", manager)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isConflict());
    }

    @Test
    void listingFiltersAndCurrentPricesForThePointOfSale() throws Exception {
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.PRODUTOS_VER);
        when(promocaoService.listar(true, 7, null)).thenReturn(List.of(dto()));
        when(promocaoService.vigentes(null)).thenReturn(List.of(new PrecoPromocionalDTO(7, "Cerveja",
                new BigDecimal("9.99"), new BigDecimal("1.00"), new BigDecimal("8.99"), 40, "Semana da cerveja",
                "PRODUTO", "PERCENTUAL", new BigDecimal("10.00"), LocalDateTime.of(2026, 12, 12, 0, 0))));

        mvc.perform(get("/promocoes").header("Authorization", viewer).param("vigentes", "true").param("idProduto", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(40));
        mvc.perform(get("/promocoes/vigentes").header("Authorization", viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].idProduto").value(7))
                .andExpect(jsonPath("$[0].precoCheio").value(9.99))
                .andExpect(jsonPath("$[0].descontoPorUnidade").value(1.00))
                .andExpect(jsonPath("$[0].precoPromocional").value(8.99))
                .andExpect(jsonPath("$[0].idPromocao").value(40))
                .andExpect(jsonPath("$[0].promocao").value("Semana da cerveja"))
                .andExpect(jsonPath("$[0].fimVigencia").value("2026-12-12T00:00:00"));
        mvc.perform(get("/promocoes").header("Authorization", viewer).param("idProduto", "abc"))
                .andExpect(status().isBadRequest());
        when(promocaoService.detalhar(404)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Promoção não encontrada"));
        mvc.perform(get("/promocoes/404").header("Authorization", viewer)).andExpect(status().isNotFound());
    }
}
