package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.ComboController;
import com.intera.adegaunderground.controller.EstoqueController;
import com.intera.adegaunderground.dto.ComboDTO;
import com.intera.adegaunderground.dto.ComboLinhaDTO;
import com.intera.adegaunderground.dto.ComponentesComboRequestDTO;
import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.MovimentoEstoqueDTO;
import com.intera.adegaunderground.dto.ResponsavelDTO;
import com.intera.adegaunderground.dto.StockProductDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.service.ComboService;
import com.intera.adegaunderground.service.EstoqueService;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** D-S (GET /estoque/movimentos) e D-P (GET /combos, GET /combos/{id}, PUT /combos/{id}/componentes). */
@WebMvcTest({EstoqueController.class, ComboController.class})
@Import({SecurityConfig.class, JwtFilter.class})
class StockAndComboRoutesTest {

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
    private EstoqueService estoqueService;
    @MockitoBean
    private ComboService comboService;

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

    // ---- D-S ----

    @Test
    void stockMovementsNeedTheHistoryPermission() throws Exception {
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.ESTOQUE_VER, PermissaoCodigo.ESTOQUE_PERDAS);
        mvc.perform(get("/estoque/movimentos").header("Authorization", viewer)).andExpect(status().isForbidden());
        mvc.perform(get("/estoque/movimentos")).andExpect(status().isUnauthorized());
        verifyNoInteractions(estoqueService);
    }

    @Test
    void stockMovementsReturnTheContractFieldsAndPassTheFilters() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_HISTORICO);
        when(estoqueService.listarMovimentos("abc", 2, 7, "PERDA", LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 5), 4)).thenReturn(new CursorPage<>(List.of(
                new MovimentoEstoqueDTO(81, new MovimentoEstoqueDTO.ProdutoRef(7, "Heineken"), "PERDA", -2, 10, 8,
                        new ResponsavelDTO(4, "João Victor"), "Quebra", null, LocalDateTime.of(2026, 12, 5, 15, 0),
                        new java.math.BigDecimal("14.70")),
                new MovimentoEstoqueDTO(80, new MovimentoEstoqueDTO.ProdutoRef(7, "Heineken"), "VENDA", -1, 11, 10,
                        null, null, 300, LocalDateTime.of(2026, 12, 5, 14, 0), null)), "next", true, 2));

        mvc.perform(get("/estoque/movimentos").header("Authorization", junior)
                        .param("cursor", "abc").param("limit", "2").param("idProduto", "7").param("tipo", "PERDA")
                        .param("dataInicio", "2026-12-01").param("dataFim", "2026-12-05").param("idFuncionario", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(81))
                .andExpect(jsonPath("$.content[0].produto.idProduto").value(7))
                .andExpect(jsonPath("$.content[0].produto.nome").value("Heineken"))
                .andExpect(jsonPath("$.content[0].tipo").value("PERDA"))
                .andExpect(jsonPath("$.content[0].delta").value(-2))
                .andExpect(jsonPath("$.content[0].saldoAnterior").value(10))
                .andExpect(jsonPath("$.content[0].saldoPosterior").value(8))
                .andExpect(jsonPath("$.content[0].responsavel.id").value(4))
                .andExpect(jsonPath("$.content[0].responsavel.nome").value("João Victor"))
                .andExpect(jsonPath("$.content[0].motivo").value("Quebra"))
                .andExpect(jsonPath("$.content[0].idEvento").value(nullValue()))
                .andExpect(jsonPath("$.content[0].criadoEm").value("2026-12-05T15:00:00"))
                .andExpect(jsonPath("$.content[1].responsavel").value(nullValue()))
                .andExpect(jsonPath("$.content[1].idEvento").value(300))
                .andExpect(jsonPath("$.content[0].custoTotal").value(14.70))
                .andExpect(jsonPath("$.content[1].custoTotal").value(nullValue()))
                .andExpect(jsonPath("$.nextCursor").value("next"))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.limit").value(2));
    }

    @Test
    void stockMovementsWithoutParametersUseTheDefaults() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_HISTORICO);
        when(estoqueService.listarMovimentos(isNull(), eq(20), isNull(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(new CursorPage<>(List.of(), null, false, 20));

        mvc.perform(get("/estoque/movimentos").header("Authorization", junior))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void stockMovementErrors() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_HISTORICO);
        mvc.perform(get("/estoque/movimentos").header("Authorization", junior).param("dataInicio", "05/12/2026"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/estoque/movimentos").header("Authorization", junior).param("idProduto", "abc"))
                .andExpect(status().isBadRequest());
        when(estoqueService.listarMovimentos(any(), anyInt(), any(), eq("QUEBRA"), any(), any(), any()))
                .thenThrow(new IllegalArgumentException("Tipo inválido."));
        mvc.perform(get("/estoque/movimentos").header("Authorization", junior).param("tipo", "QUEBRA"))
                .andExpect(status().isBadRequest());
    }

    // ---- D-P ----

    private static ComboDTO combo() {
        return new ComboDTO(30, "Combo Vodka + Gelo", new BigDecimal("89.90"), true, List.of(
                new ComboDTO.ComponenteComboDTO(5, "Vodka", "BEBIDA_UNIDADE", true, 1, null),
                new ComboDTO.ComponenteComboDTO(6, "Gelo", "DIVERSOS", null, 2, null)));
    }

    @Test
    void comboListKeepsTheOldFieldNames() throws Exception {
        String user = loginAs("joao@adega.com");
        StockProductDTO pai = new StockProductDTO(30, "Combo", new BigDecimal("89.90"), true, "OUTROS", 0, 0, 0, null,
                new StockProductDTO.CategoryDTO(9, "COMBO"), null, null, null, null, null);
        StockProductDTO filho = new StockProductDTO(5, "Vodka", new BigDecimal("50.00"), true, "GARRAFA", 1000, 2, 8,
                null, new StockProductDTO.CategoryDTO(1, "BEBIDA_UNIDADE"), null, new BigDecimal("32.50"),
                null, null, null);
        when(comboService.listar()).thenReturn(List.of(new ComboLinhaDTO(pai, filho, 1, null)));

        mvc.perform(get("/combos").header("Authorization", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].produtoPai.idProduto").value(30))
                .andExpect(jsonPath("$[0].produtoPai.nome").value("Combo"))
                .andExpect(jsonPath("$[0].produtoPai.categoria.categoria").value("COMBO"))
                .andExpect(jsonPath("$[0].produtoFilho.idProduto").value(5))
                .andExpect(jsonPath("$[0].produtoFilho.preco").value(50.00))
                .andExpect(jsonPath("$[0].quantidade").value(1));
        mvc.perform(get("/combos")).andExpect(status().isUnauthorized());
    }

    @Test
    void comboByIdReturnsTheLeanDto() throws Exception {
        String user = loginAs("joao@adega.com");
        when(comboService.buscar(30)).thenReturn(combo());

        mvc.perform(get("/combos/30").header("Authorization", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idCombo").value(30))
                .andExpect(jsonPath("$.nome").value("Combo Vodka + Gelo"))
                .andExpect(jsonPath("$.preco").value(89.90))
                .andExpect(jsonPath("$.ativo").value(true))
                .andExpect(jsonPath("$.componentes[0].idProduto").value(5))
                .andExpect(jsonPath("$.componentes[0].nome").value("Vodka"))
                .andExpect(jsonPath("$.componentes[0].categoria").value("BEBIDA_UNIDADE"))
                .andExpect(jsonPath("$.componentes[0].quantidade").value(1))
                .andExpect(jsonPath("$.componentes[1].quantidade").value(2))
                .andExpect(jsonPath("$.produtoPai").doesNotExist());

        when(comboService.buscar(99)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Combo não encontrado."));
        mvc.perform(get("/combos/99").header("Authorization", user)).andExpect(status().isNotFound());
        when(comboService.buscar(5)).thenThrow(new IllegalArgumentException("não é da categoria COMBO"));
        mvc.perform(get("/combos/5").header("Authorization", user)).andExpect(status().isBadRequest());
    }

    @Test
    void replacingComponentsNeedsTheCreatePermission() throws Exception {
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.PRODUTOS_VER, PermissaoCodigo.PRODUTOS_EXCLUIR);
        mvc.perform(put("/combos/30/componentes").header("Authorization", viewer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"componentes\":[{\"idProduto\":5,\"quantidade\":1}]}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(comboService);
    }

    @Test
    void replacingComponentsPassesTheListAndReturnsTheCombo() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        when(comboService.substituirComponentes(eq(30), any())).thenReturn(combo());

        mvc.perform(put("/combos/30/componentes").header("Authorization", editor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"componentes\":[{\"idProduto\":5,\"quantidade\":1},{\"idProduto\":6,\"quantidade\":2}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idCombo").value(30))
                .andExpect(jsonPath("$.componentes.length()").value(2));
        verify(comboService).substituirComponentes(30, new ComponentesComboRequestDTO(List.of(
                new ComponentesComboRequestDTO.Item(5, 1, null), new ComponentesComboRequestDTO.Item(6, 2, null))));
    }

    @Test
    void invalidComponentListsAreRejected() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        for (String body : new String[]{
                "{}",
                "{\"componentes\":[]}",
                "{\"componentes\":[null]}",
                "{\"componentes\":[{\"idProduto\":5}]}",
                "{\"componentes\":[{\"idProduto\":5,\"quantidade\":0}]}",
                "{\"componentes\":[{\"idProduto\":5,\"quantidade\":-1}]}",
                "{\"componentes\":[{\"quantidade\":1}]}"}) {
            mvc.perform(put("/combos/30/componentes").header("Authorization", editor)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(comboService);

        when(comboService.substituirComponentes(eq(30), any()))
                .thenThrow(new IllegalArgumentException("combo dentro de combo não é permitido"));
        mvc.perform(put("/combos/30/componentes").header("Authorization", editor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"componentes\":[{\"idProduto\":31,\"quantidade\":1}]}"))
                .andExpect(status().isBadRequest());
    }

    // ---- DRINK: composição com ml por ingrediente (mesma rota /combos) ----

    private static ComboDTO drink() {
        return new ComboDTO(40, "Copão Cavalo de Troia", new BigDecimal("25.00"), true, List.of(
                new ComboDTO.ComponenteComboDTO(4, "Vodka Smirnoff", "BEBIDA_UNIDADE", true, 1, 50),
                new ComboDTO.ComponenteComboDTO(9, "Gelo de Coco", "DIVERSOS", true, 2, null)));
    }

    @Test
    void drinkByIdReturnsMlPerIngredient() throws Exception {
        String user = loginAs("joao@adega.com");
        when(comboService.buscar(40)).thenReturn(drink());

        mvc.perform(get("/combos/40").header("Authorization", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idCombo").value(40))
                .andExpect(jsonPath("$.componentes[0].quantidade").value(1))
                .andExpect(jsonPath("$.componentes[0].quantidadeMl").value(50))
                .andExpect(jsonPath("$.componentes[1].quantidade").value(2))
                .andExpect(jsonPath("$.componentes[1].quantidadeMl").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void comboListExposesQuantidadeMl() throws Exception {
        String user = loginAs("joao@adega.com");
        StockProductDTO pai = new StockProductDTO(40, "Copão", new BigDecimal("25.00"), true, "ND", null, 0, 0, null,
                new StockProductDTO.CategoryDTO(4, "DRINK"), null, null, null, null, null);
        StockProductDTO filho = new StockProductDTO(4, "Vodka Smirnoff", new BigDecimal("45.00"), true, "GARRAFA", 998,
                10, 15, null, new StockProductDTO.CategoryDTO(1, "BEBIDA_UNIDADE"), null, null, null, null, null);
        when(comboService.listar()).thenReturn(List.of(new ComboLinhaDTO(pai, filho, 1, 50)));

        mvc.perform(get("/combos").header("Authorization", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].produtoPai.categoria.categoria").value("DRINK"))
                .andExpect(jsonPath("$[0].quantidade").value(1))
                .andExpect(jsonPath("$[0].quantidadeMl").value(50));
    }

    @Test
    void replacingDrinkComponentsAcceptsMlWithoutQuantity() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        when(comboService.substituirComponentes(eq(40), any())).thenReturn(drink());

        mvc.perform(put("/combos/40/componentes").header("Authorization", editor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"componentes\":[{\"idProduto\":4,\"quantidadeMl\":50},"
                                + "{\"idProduto\":9,\"quantidade\":2}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.componentes[0].quantidadeMl").value(50));
        verify(comboService).substituirComponentes(40, new ComponentesComboRequestDTO(List.of(
                new ComponentesComboRequestDTO.Item(4, null, 50), new ComponentesComboRequestDTO.Item(9, 2, null))));
    }

    @Test
    void drinkItemWithoutQuantityAndWithoutMlIsRejectedBeforeTheService() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        for (String body : new String[]{
                "{\"componentes\":[{\"idProduto\":4}]}",
                "{\"componentes\":[{\"idProduto\":4,\"quantidade\":0}]}",
                "{\"componentes\":[{\"quantidadeMl\":50}]}"}) {
            mvc.perform(put("/combos/40/componentes").header("Authorization", editor)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(comboService);
    }

    @Test
    void invalidMlRuleFromTheServiceIsABadRequestWithTheMessage() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        String message = "Ingrediente em ml precisa ser uma garrafa (BEBIDA_UNIDADE): \"Gelo de Coco\" (id 9) não é. "
                + "Para outros itens, informe a quantidade em unidades.";
        when(comboService.substituirComponentes(eq(40), any())).thenThrow(new IllegalArgumentException(message));

        mvc.perform(put("/combos/40/componentes").header("Authorization", editor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"componentes\":[{\"idProduto\":9,\"quantidadeMl\":100}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(message));
    }
}
