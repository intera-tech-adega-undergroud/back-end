package com.intera.adegaunderground.config;

import com.intera.adegaunderground.controller.ProdutoController;
import com.intera.adegaunderground.controller.UnidadeBebidaController;
import com.intera.adegaunderground.dto.HistoricoPrecoDTO;
import com.intera.adegaunderground.dto.MovimentoVolumeDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.OrigemPreco;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.TipoSaidaVolume;
import com.intera.adegaunderground.repository.CategoriaRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.repository.UnidadeBebidaRepository;
import com.intera.adegaunderground.service.CursorPaginationService;
import com.intera.adegaunderground.service.EstoqueService;
import com.intera.adegaunderground.service.HistoricoPrecoService;
import com.intera.adegaunderground.service.UnidadeBebidaService;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Rotas do D-K (histórico de preços, exclusão lógica de produto) e do D-H/D-I (saídas e movimentos da garrafa,
 * exclusão de garrafa com movimentos): permissões, contrato JSON e códigos de erro.
 */
@WebMvcTest({ProdutoController.class, UnidadeBebidaController.class})
@Import({SecurityConfig.class, JwtFilter.class})
class ProductAndBottleRoutesTest {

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
    private ProdutoRepository produtoRepository;
    @MockitoBean
    private CategoriaRepository categoriaRepository;
    @MockitoBean
    private CursorPaginationService pagination;
    @MockitoBean
    private HistoricoPrecoService historicoPrecoService;
    @MockitoBean
    private UnidadeBebidaRepository unidadeBebidaRepository;
    @MockitoBean
    private UnidadeBebidaService unidadeBebidaService;
    @MockitoBean
    private EstoqueService estoqueService;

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

    // ---- D-K: histórico de preços ----

    @Test
    void priceHistoryRequiresThePricePermission() throws Exception {
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER, PermissaoCodigo.ESTOQUE_HISTORICO);

        mvc.perform(get("/produtos/7/historico-preco").header("Authorization", viewer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/produtos/7/historico-preco"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(historicoPrecoService);
    }

    @Test
    void priceHistoryReturnsTheContractFields() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.PRODUTOS_PRECO);
        when(historicoPrecoService.listar(7, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))).thenReturn(List.of(
                new HistoricoPrecoDTO(new BigDecimal("10.00"), new BigDecimal("12.00"), 2, "Junior",
                        LocalDateTime.of(2026, 11, 20, 18, 30), OrigemPreco.APLICACAO),
                new HistoricoPrecoDTO(null, new BigDecimal("10.00"), null, null,
                        LocalDateTime.of(2026, 11, 1, 9, 0), OrigemPreco.INICIAL)));

        mvc.perform(get("/produtos/7/historico-preco").header("Authorization", junior)
                        .param("dataInicio", "2026-11-01").param("dataFim", "2026-11-30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].precoAnterior").value(10.00))
                .andExpect(jsonPath("$[0].precoNovo").value(12.00))
                .andExpect(jsonPath("$[0].idFuncionario").value(2))
                .andExpect(jsonPath("$[0].funcionario").value("Junior"))
                .andExpect(jsonPath("$[0].alteradoEm").value("2026-11-20T18:30:00"))
                .andExpect(jsonPath("$[0].origem").value("APLICACAO"))
                .andExpect(jsonPath("$[1].precoAnterior").value(nullValue()))
                .andExpect(jsonPath("$[1].funcionario").value(nullValue()))
                .andExpect(jsonPath("$[1].origem").value("INICIAL"));
    }

    @Test
    void priceHistoryWithoutDatesPassesNullsToTheService() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.PRODUTOS_PRECO);

        mvc.perform(get("/produtos/7/historico-preco").header("Authorization", junior))
                .andExpect(status().isOk());
        verify(historicoPrecoService).listar(7, null, null);
    }

    @Test
    void priceHistoryErrors() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.PRODUTOS_PRECO);
        when(historicoPrecoService.listar(eq(99), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado"));
        when(historicoPrecoService.listar(eq(7), eq(LocalDate.of(2026, 12, 3)), eq(LocalDate.of(2026, 12, 1))))
                .thenThrow(new IllegalArgumentException("A data inicial não pode ser depois da data final."));

        mvc.perform(get("/produtos/99/historico-preco").header("Authorization", junior))
                .andExpect(status().isNotFound());
        mvc.perform(get("/produtos/7/historico-preco").header("Authorization", junior)
                        .param("dataInicio", "2026-12-03").param("dataFim", "2026-12-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/produtos/7/historico-preco").header("Authorization", junior)
                        .param("dataInicio", "03/12/2026").param("dataFim", "2026-12-04"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void otherProductReadsStillOnlyNeedTheViewPermission() throws Exception {
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER);
        when(produtoRepository.findById(7)).thenReturn(Optional.of(new Produto()));

        mvc.perform(get("/produtos/7").header("Authorization", viewer)).andExpect(status().isOk());
    }

    // ---- D-K: exclusão lógica ----

    @Test
    void deletingAProductOnlyDeactivatesIt() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.PRODUTOS_EXCLUIR);
        Produto p = new Produto();
        p.setIdProduto(7);
        p.setAtivo(true);
        when(produtoRepository.findById(7)).thenReturn(Optional.of(p));

        mvc.perform(delete("/produtos/7").header("Authorization", junior)).andExpect(status().isNoContent());

        assertFalse(p.getAtivo());
        verify(produtoRepository).save(p);
        verify(produtoRepository, never()).deleteById(any());
        verify(produtoRepository, never()).delete(any());
    }

    @Test
    void deletingAnAlreadyInactiveProductIsStill204AndWritesNothing() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.PRODUTOS_EXCLUIR);
        Produto p = new Produto();
        p.setIdProduto(7);
        p.setAtivo(false);
        when(produtoRepository.findById(7)).thenReturn(Optional.of(p));

        mvc.perform(delete("/produtos/7").header("Authorization", junior)).andExpect(status().isNoContent());
        verify(produtoRepository, never()).save(any());
    }

    @Test
    void deletingAnUnknownProductIsNotFoundAndNeedsTheDeletePermission() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.PRODUTOS_EXCLUIR);
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER, PermissaoCodigo.PRODUTOS_CRIAR);
        when(produtoRepository.findById(99)).thenReturn(Optional.empty());

        mvc.perform(delete("/produtos/99").header("Authorization", junior)).andExpect(status().isNotFound());
        mvc.perform(delete("/produtos/7").header("Authorization", viewer)).andExpect(status().isForbidden());
    }

    // ---- D-H: saídas de ml ----

    private static final String EXIT_BODY = "{\"tipo\":\"AMOSTRA\",\"ml\":30,\"motivo\":\"degustação\"}";

    @Test
    void bottleExitRequiresTheLossPermission() throws Exception {
        String seller = loginAs("joao@adega.com", PermissaoCodigo.ESTOQUE_VER, PermissaoCodigo.ESTOQUE_AJUSTE);

        mvc.perform(post("/unidadesBebidas/1/saidas").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content(EXIT_BODY))
                .andExpect(status().isForbidden());
        verifyNoInteractions(unidadeBebidaService);
    }

    @Test
    void bottleExitIsCreatedWithTheMovement() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_PERDAS);
        when(unidadeBebidaService.registrarSaida(eq(1), any())).thenReturn(new MovimentoVolumeDTO(50, 1, "AMOSTRA",
                -30, 900, 870, null, null, 3, "Junior", "degustação", LocalDateTime.of(2026, 12, 5, 20, 0),
                new BigDecimal("2.67")));

        mvc.perform(post("/unidadesBebidas/1/saidas").header("Authorization", junior)
                        .contentType(MediaType.APPLICATION_JSON).content(EXIT_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipo").value("AMOSTRA"))
                .andExpect(jsonPath("$.mlDelta").value(-30))
                .andExpect(jsonPath("$.mlAnterior").value(900))
                .andExpect(jsonPath("$.mlPosterior").value(870))
                .andExpect(jsonPath("$.idFuncionario").value(3))
                .andExpect(jsonPath("$.funcionario").value("Junior"))
                .andExpect(jsonPath("$.motivo").value("degustação"))
                .andExpect(jsonPath("$.custoTotal").value(2.67));
        verify(unidadeBebidaService).registrarSaida(1,
                new com.intera.adegaunderground.dto.SaidaVolumeRequestDTO(TipoSaidaVolume.AMOSTRA, 30, "degustação"));
    }

    @Test
    void invalidBottleExitsAreRejected() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_PERDAS);

        for (String body : new String[]{
                EXIT_BODY.replace("AMOSTRA", "VENDA"),
                EXIT_BODY.replace("AMOSTRA", "AJUSTE"),
                EXIT_BODY.replace("\"ml\":30", "\"ml\":0"),
                EXIT_BODY.replace("\"ml\":30", "\"ml\":-5"),
                EXIT_BODY.replace("\"motivo\":\"degustação\"", "\"motivo\":\" \""),
                EXIT_BODY.replace(",\"motivo\":\"degustação\"", ""),
                EXIT_BODY.replace("\"tipo\":\"AMOSTRA\",", "")}) {
            mvc.perform(post("/unidadesBebidas/1/saidas").header("Authorization", junior)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(unidadeBebidaService);
    }

    @Test
    void bottleExitAboveTheVolumeIsAConflict() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_PERDAS);
        when(unidadeBebidaService.registrarSaida(eq(1), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "maior que o volume"));

        mvc.perform(post("/unidadesBebidas/1/saidas").header("Authorization", junior)
                        .contentType(MediaType.APPLICATION_JSON).content(EXIT_BODY))
                .andExpect(status().isConflict());
    }

    // ---- Movimentos e exclusão da garrafa ----

    @Test
    void bottleMovementsNeedTheStockViewPermission() throws Exception {
        String stock = loginAs("estoque@adega.com", PermissaoCodigo.ESTOQUE_VER);
        String seller = loginAs("joao@adega.com", PermissaoCodigo.VENDAS_REGISTRAR);
        when(unidadeBebidaService.movimentos(1)).thenReturn(List.of());

        mvc.perform(get("/unidadesBebidas/1/movimentos").header("Authorization", stock))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
        mvc.perform(get("/unidadesBebidas/1/movimentos").header("Authorization", seller))
                .andExpect(status().isForbidden());
    }

    @Test
    void deletingABottleWithMovementsIsAConflict() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_PERDAS);
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "tem movimentações"))
                .when(unidadeBebidaService).excluir(1);

        mvc.perform(delete("/unidadesBebidas/1").header("Authorization", junior))
                .andExpect(status().isConflict());
        mvc.perform(delete("/unidadesBebidas/2").header("Authorization", junior))
                .andExpect(status().isNoContent());
        verify(unidadeBebidaService).excluir(2);
        verify(unidadeBebidaRepository, never()).deleteById(anyInt());
    }

    @Test
    void bottlePutGoesThroughTheServiceThatRecordsTheAdjustment() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_AJUSTE);

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/unidadesBebidas/1")
                        .header("Authorization", junior).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mlInicial\":1000,\"mlAtual\":850,\"status\":\"ABERTO\",\"produto\":{\"idProduto\":20}}"))
                .andExpect(status().isOk());
        verify(unidadeBebidaService).atualizar(eq(1), any());
    }

    // Migration 015: o AJUSTE do PUT leva motivo. Campo opcional no corpo, até 255, e não sai na resposta.
    private static final String PUT_BODY =
            "{\"mlInicial\":1000,\"mlAtual\":850,\"status\":\"ABERTO\",\"produto\":{\"idProduto\":20}%s}";

    @Test
    void bottlePutAcceptsAnOptionalReasonAndPassesItToTheService() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_AJUSTE);
        org.mockito.ArgumentCaptor<com.intera.adegaunderground.entity.UnidadeBebida> sent =
                org.mockito.ArgumentCaptor.forClass(com.intera.adegaunderground.entity.UnidadeBebida.class);
        when(unidadeBebidaService.atualizar(eq(1), sent.capture())).thenAnswer(i -> i.getArgument(1));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/unidadesBebidas/1")
                        .header("Authorization", junior).contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(PUT_BODY, ",\"motivo\":\"contagem\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mlAtual").value(850))
                .andExpect(jsonPath("$.motivo").doesNotExist());
        org.junit.jupiter.api.Assertions.assertEquals("contagem", sent.getValue().getMotivo());
    }

    @Test
    void bottlePutWithAReasonOver255CharactersIsRejected() throws Exception {
        String junior = loginAs("junior@adega.com", PermissaoCodigo.ESTOQUE_AJUSTE);

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/unidadesBebidas/1")
                        .header("Authorization", junior).contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(PUT_BODY, ",\"motivo\":\"" + "x".repeat(256) + "\"")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(unidadeBebidaService);
    }

    // ---- D-N: listagens ocultam excluídos; reativação pelo PUT ----

    private Produto stored(int id, boolean active) {
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome("Heineken");
        p.setPreco(new BigDecimal("12.50"));
        p.setAtivo(active);
        p.setImagem("https://cdn.exemplo.com/heineken.png");
        when(produtoRepository.findById(id)).thenReturn(Optional.of(p));
        when(produtoRepository.save(any(Produto.class))).thenAnswer(i -> i.getArgument(0));
        com.intera.adegaunderground.entity.Categoria c = new com.intera.adegaunderground.entity.Categoria();
        c.setCategoria(com.intera.adegaunderground.entity.CategoriaBebida.BEBIDA_UNIDADE);
        when(categoriaRepository.findByCategoria(com.intera.adegaunderground.entity.CategoriaBebida.BEBIDA_UNIDADE))
                .thenReturn(c);
        return p;
    }

    private static String productBody(String extra) {
        return "{\"nome\":\"Heineken\",\"preco\":12.50,\"embalagem\":\"GARRAFA\",\"volumeMl\":600,"
                + "\"qtdMinima\":2,\"qtdUnidade\":10,\"categoria\":\"BEBIDA_UNIDADE\"" + extra + "}";
    }

    private org.springframework.test.web.servlet.ResultActions put(String url, String auth, String body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url)
                .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void productListHidesDeletedProductsUnlessAsked() throws Exception {
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER);
        Produto active = stored(1, true);
        Produto deleted = stored(2, false);
        when(produtoRepository.listar(false)).thenReturn(List.of(active));
        when(produtoRepository.listar(true)).thenReturn(List.of(active, deleted));

        mvc.perform(get("/produtos").header("Authorization", viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/produtos").param("incluirInativos", "true").header("Authorization", viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].ativo").value(false));
        verify(produtoRepository, never()).findAll();
    }

    @Test
    void pagedStockPassesTheInactiveFlag() throws Exception {
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER);

        mvc.perform(get("/produtos/paginados").header("Authorization", viewer)).andExpect(status().isOk());
        mvc.perform(get("/produtos/paginados").param("incluirInativos", "true").param("busca", "hei")
                .header("Authorization", viewer)).andExpect(status().isOk());

        verify(pagination).findStock(null, 5, "", false);
        verify(pagination).findStock(null, 5, "hei", true);
    }

    @Test
    void searchByNameHidesDeletedProductsUnlessAsked() throws Exception {
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER);
        Produto deleted = stored(2, false);
        when(produtoRepository.buscarPorNome("Heineken", false)).thenReturn(List.of());
        when(produtoRepository.buscarPorNome("Heineken", true)).thenReturn(List.of(deleted));

        mvc.perform(get("/produtos/nome/Heineken").header("Authorization", viewer))
                .andExpect(status().isNotFound());
        mvc.perform(get("/produtos/nome/Heineken").param("incluirInativos", "true").header("Authorization", viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idProduto").value(2))
                .andExpect(jsonPath("$.ativo").value(false));
    }

    @Test
    void productByIdStillReturnsDeletedProductsWithTheImage() throws Exception {
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER);
        stored(2, false);

        mvc.perform(get("/produtos/2").header("Authorization", viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ativo").value(false))
                .andExpect(jsonPath("$.imagem").value("https://cdn.exemplo.com/heineken.png"));
    }

    @Test
    void putWithActiveTrueReactivatesWithTheCreatePermission() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        Produto p = stored(2, false);

        put("/produtos/2", editor, productBody(",\"ativo\":true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ativo").value(true));
        org.junit.jupiter.api.Assertions.assertTrue(p.getAtivo());
        verify(produtoRepository).save(p);
    }

    @Test
    void putWithoutActiveKeepsTheCurrentState() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        Produto p = stored(2, false);

        put("/produtos/2", editor, productBody("")).andExpect(status().isOk());
        assertFalse(p.getAtivo());
    }

    @Test
    void reactivationNeedsTheCreatePermission() throws Exception {
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER, PermissaoCodigo.PRODUTOS_EXCLUIR);
        stored(2, false);

        put("/produtos/2", viewer, productBody(",\"ativo\":true")).andExpect(status().isForbidden());
        verify(produtoRepository, never()).save(any());
    }

    @Test
    void deactivatingThroughPutNeedsTheDeletePermission() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        String manager = loginAs("junior@adega.com", PermissaoCodigo.PRODUTOS_CRIAR, PermissaoCodigo.PRODUTOS_EXCLUIR);
        Produto p = stored(2, true);

        put("/produtos/2", editor, productBody(",\"ativo\":false")).andExpect(status().isForbidden());
        org.junit.jupiter.api.Assertions.assertTrue(p.getAtivo());
        verify(produtoRepository, never()).save(any());

        put("/produtos/2", manager, productBody(",\"ativo\":false")).andExpect(status().isOk());
        assertFalse(p.getAtivo());
    }

    // ---- D-O: imagem (URL http/https, até 255) ----

    @Test
    void putSetsTheImageAndReturnsIt() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        Produto p = stored(2, true);

        put("/produtos/2", editor, productBody(",\"imagem\":\"  http://img.adega.com/a.jpg \""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imagem").value("http://img.adega.com/a.jpg"));
        org.junit.jupiter.api.Assertions.assertEquals("http://img.adega.com/a.jpg", p.getImagem());
    }

    @Test
    void putWithAnEmptyImageRemovesItAndWithoutTheFieldKeepsIt() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        Produto p = stored(2, true);

        put("/produtos/2", editor, productBody("")).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals("https://cdn.exemplo.com/heineken.png", p.getImagem());

        put("/produtos/2", editor, productBody(",\"imagem\":\"\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imagem").value(nullValue()));
        org.junit.jupiter.api.Assertions.assertNull(p.getImagem());
    }

    @Test
    void invalidImagesAreRejected() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        Produto p = stored(2, true);

        for (String image : new String[]{
                "ftp://img.adega.com/a.jpg",
                "javascript:alert(1)",
                "data:image/png;base64,AAAA",
                "img.adega.com/a.jpg",
                "/imagens/a.jpg",
                "https://img adega.com/a.jpg",
                "https://",
                "https://img.adega.com/" + "a".repeat(240)}) {
            put("/produtos/2", editor, productBody(",\"imagem\":\"" + image + "\""))
                    .andExpect(status().isBadRequest());
            mvc.perform(post("/produtos").header("Authorization", editor)
                            .contentType(MediaType.APPLICATION_JSON).content(productBody(",\"imagem\":\"" + image + "\"")))
                    .andExpect(status().isBadRequest());
        }
        org.junit.jupiter.api.Assertions.assertEquals("https://cdn.exemplo.com/heineken.png", p.getImagem());
        verify(produtoRepository, never()).save(any());
        verifyNoInteractions(estoqueService);
    }

    @Test
    void createAcceptsTheImageAndIgnoresActive() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        stored(2, true);
        when(estoqueService.cadastrar(any(Produto.class))).thenAnswer(i -> i.getArgument(0));

        mvc.perform(post("/produtos").header("Authorization", editor).contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(",\"imagem\":\"https://img.adega.com/a.png\",\"ativo\":false")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.imagem").value("https://img.adega.com/a.png"))
                .andExpect(jsonPath("$.ativo").value(true));
    }

    // ---- Custo unitário (tbl_produto.custo_unitario, 010) ----

    @Test
    void createStoresTheUnitCostOrLeavesItEmpty() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        stored(2, true);
        when(estoqueService.cadastrar(any(Produto.class))).thenAnswer(i -> i.getArgument(0));

        mvc.perform(post("/produtos").header("Authorization", editor).contentType(MediaType.APPLICATION_JSON)
                        .content(productBody(",\"custoUnitario\":7.35")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.custoUnitario").value(7.35));
        verify(estoqueService).cadastrar(org.mockito.ArgumentMatchers.argThat(
                p -> p.getCustoUnitario() != null && p.getCustoUnitario().compareTo(new BigDecimal("7.35")) == 0));

        // Sem o campo e com null explícito: produto sem custo.
        for (String extra : new String[]{"", ",\"custoUnitario\":null"}) {
            mvc.perform(post("/produtos").header("Authorization", editor).contentType(MediaType.APPLICATION_JSON)
                            .content(productBody(extra)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.custoUnitario").value(nullValue()));
        }
        verify(estoqueService, times(2)).cadastrar(org.mockito.ArgumentMatchers.argThat(p -> p.getCustoUnitario() == null));
    }

    @Test
    void putWithoutTheCostKeepsItNullClearsItAndANumberReplacesIt() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        Produto p = stored(2, true);
        p.setCustoUnitario(new BigDecimal("6.00"));

        put("/produtos/2", editor, productBody(""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.custoUnitario").value(6.00));
        org.junit.jupiter.api.Assertions.assertEquals(new BigDecimal("6.00"), p.getCustoUnitario());

        put("/produtos/2", editor, productBody(",\"custoUnitario\":8.10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.custoUnitario").value(8.10));
        org.junit.jupiter.api.Assertions.assertEquals(0, new BigDecimal("8.10").compareTo(p.getCustoUnitario()));

        put("/produtos/2", editor, productBody(",\"custoUnitario\":null"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.custoUnitario").value(nullValue()));
        org.junit.jupiter.api.Assertions.assertNull(p.getCustoUnitario());
    }

    @Test
    void invalidUnitCostsAreRejected() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        Produto p = stored(2, true);
        p.setCustoUnitario(new BigDecimal("6.00"));

        for (String cost : new String[]{"-0.01", "-5", "1.234", "123456789.00", "\"abc\""}) {
            String body = productBody(",\"custoUnitario\":" + cost);
            mvc.perform(post("/produtos").header("Authorization", editor)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
            put("/produtos/2", editor, body).andExpect(status().isBadRequest());
        }
        org.junit.jupiter.api.Assertions.assertEquals(new BigDecimal("6.00"), p.getCustoUnitario());
        verify(produtoRepository, never()).save(any());
        verifyNoInteractions(estoqueService);
    }

    @Test
    void paginatedStockListExposesTheUnitCostNextToTheLegacyPurchaseValue() throws Exception {
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER);
        Produto withCost = stored(1, true);
        withCost.setCustoUnitario(new BigDecimal("7.35"));
        withCost.setValorCompra(7);
        Produto withoutCost = stored(2, true);
        when(pagination.findStock(null, 5, "", false)).thenReturn(new com.intera.adegaunderground.dto.CursorPage<>(
                List.of(com.intera.adegaunderground.dto.StockProductDTO.from(withCost),
                        com.intera.adegaunderground.dto.StockProductDTO.from(withoutCost)), null, false, 5));

        mvc.perform(get("/produtos/paginados").header("Authorization", viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].custoUnitario").value(7.35))
                .andExpect(jsonPath("$.content[0].valorCompra").value(7))
                .andExpect(jsonPath("$.content[1].custoUnitario").value(nullValue()))
                .andExpect(jsonPath("$.content[1].valorCompra").value(nullValue()));
    }

    // ---- Mensagem de JSON inválido: campo e valores aceitos ----

    private org.springframework.test.web.servlet.ResultActions create(String auth, String body) throws Exception {
        return mvc.perform(post("/produtos").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static org.springframework.test.web.servlet.ResultMatcher noLeak() {
        return result -> {
            String body = result.getResponse().getContentAsString();
            org.junit.jupiter.api.Assertions.assertFalse(body.contains("com.intera"), body);
            org.junit.jupiter.api.Assertions.assertFalse(body.contains("tools.jackson"), body);
            org.junit.jupiter.api.Assertions.assertFalse(body.contains("java."), body);
            org.junit.jupiter.api.Assertions.assertFalse(body.contains("CAIXA") || body.contains("CERVEJA")
                    || body.contains("doze reais"), body);
        };
    }

    @Test
    void invalidPackagingNamesTheFieldAndTheAcceptedValues() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        create(editor, productBody("").replace("\"GARRAFA\"", "\"CAIXA\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Valor inválido para \"embalagem\". Valores aceitos: ND, GARRAFA, LATA."))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(noLeak());
        verifyNoInteractions(estoqueService);
    }

    @Test
    void invalidCategoryNamesTheFieldAndTheAcceptedValues() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        stored(2, true);
        String body = productBody("").replace("\"BEBIDA_UNIDADE\"", "\"CERVEJA\"");
        String expected = "Valor inválido para \"categoria\". Valores aceitos: "
                + "BEBIDA_UNIDADE, BEBIDA_FRACIONADA, DIVERSOS, DRINK, COMBO.";
        create(editor, body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(expected)).andExpect(noLeak());
        put("/produtos/2", editor, body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(expected)).andExpect(noLeak());
        verify(produtoRepository, never()).save(any());
    }

    @Test
    void wrongTypeInPriceNamesTheField() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        for (String price : new String[]{"\"doze reais\"", "{}", "[1]", "true"}) {
            create(editor, productBody("").replace("\"preco\":12.50", "\"preco\":" + price))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Valor inválido para \"preco\". Esperado um número."))
                    .andExpect(noLeak());
        }
        verifyNoInteractions(estoqueService);
    }

    @Test
    void malformedJsonKeepsTheGenericMessage() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        for (String body : new String[]{"{\"nome\":\"Heineken\",", "{nome:1}", "not json", ""}) {
            create(editor, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Envie um corpo JSON válido com os campos e tipos esperados."))
                    .andExpect(jsonPath("$.length()").value(2));
        }
        verifyNoInteractions(estoqueService);
    }

    // ---- D-R: entrada, saldo inicial e perda/amostra/ajuste por unidade ----

    @Test
    void createGoesThroughTheStockServiceWithTheInitialQuantity() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        stored(2, true);
        when(estoqueService.cadastrar(any(Produto.class))).thenAnswer(i -> {
            Produto p = i.getArgument(0);
            p.setIdProduto(50);
            return p;
        });

        mvc.perform(post("/produtos").header("Authorization", editor).contentType(MediaType.APPLICATION_JSON)
                        .content(productBody("")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.idProduto").value(50))
                .andExpect(jsonPath("$.qtdUnidade").value(10));
        verify(estoqueService).cadastrar(org.mockito.ArgumentMatchers.argThat(p -> p.getQtdUnidade() == 10));
        verify(produtoRepository, never()).save(any());
    }

    @Test
    void entryNeedsTheEntryPermissionAndPassesTheOptionalReason() throws Exception {
        String viewer = loginAs("ver@adega.com", PermissaoCodigo.PRODUTOS_VER, PermissaoCodigo.ESTOQUE_PERDAS);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/produtos/7/entrada")
                        .header("Authorization", viewer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantidade\":5}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(estoqueService);

        String stock = loginAs("estoque@adega.com", PermissaoCodigo.ESTOQUE_ENTRADA);
        Produto p = new Produto();
        p.setIdProduto(7);
        p.setQtdUnidade(15);
        when(estoqueService.registrarEntrada(7, 5, "NF 123")).thenReturn(p);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/produtos/7/entrada")
                        .header("Authorization", stock).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantidade\":5,\"motivo\":\"NF 123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idProduto").value(7))
                .andExpect(jsonPath("$.qtdUnidade").value(15));

        when(estoqueService.registrarEntrada(7, 5, null)).thenReturn(p);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/produtos/7/entrada")
                        .header("Authorization", stock).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantidade\":5}"))
                .andExpect(status().isOk());
        verify(estoqueService).registrarEntrada(7, 5, null);
    }

    @Test
    void invalidEntriesAreRejected() throws Exception {
        String stock = loginAs("estoque@adega.com", PermissaoCodigo.ESTOQUE_ENTRADA);
        for (String body : new String[]{"{\"quantidade\":0}", "{}",
                "{\"quantidade\":1,\"motivo\":\"" + "a".repeat(256) + "\"}"}) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/produtos/7/entrada")
                            .header("Authorization", stock).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(estoqueService);

        when(estoqueService.registrarEntrada(99, 1, null))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado."));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/produtos/99/entrada")
                        .header("Authorization", stock).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantidade\":1}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void movementRouteNeedsALossOrAdjustmentPermission() throws Exception {
        String entry = loginAs("entrada@adega.com", PermissaoCodigo.ESTOQUE_ENTRADA, PermissaoCodigo.PRODUTOS_CRIAR);
        mvc.perform(post("/produtos/7/movimentos").header("Authorization", entry)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"PERDA\",\"quantidade\":1,\"motivo\":\"Quebra\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/produtos/7/movimentos").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"PERDA\",\"quantidade\":1,\"motivo\":\"Quebra\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(estoqueService);
    }

    @Test
    void movementIsCreatedWithTheLedgerRow() throws Exception {
        String loss = loginAs("perdas@adega.com", PermissaoCodigo.ESTOQUE_PERDAS);
        when(estoqueService.registrarMovimento(eq(7), any())).thenReturn(new com.intera.adegaunderground.dto.MovimentoEstoqueDTO(
                81, new com.intera.adegaunderground.dto.MovimentoEstoqueDTO.ProdutoRef(7, "Heineken"), "PERDA", -2, 10, 8,
                new com.intera.adegaunderground.dto.ResponsavelDTO(4, "João Victor"), "Quebra", null,
                LocalDateTime.of(2026, 12, 5, 15, 0), null));

        mvc.perform(post("/produtos/7/movimentos").header("Authorization", loss)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"PERDA\",\"quantidade\":2,\"motivo\":\"Quebra\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(81))
                .andExpect(jsonPath("$.produto.idProduto").value(7))
                .andExpect(jsonPath("$.produto.nome").value("Heineken"))
                .andExpect(jsonPath("$.tipo").value("PERDA"))
                .andExpect(jsonPath("$.delta").value(-2))
                .andExpect(jsonPath("$.saldoAnterior").value(10))
                .andExpect(jsonPath("$.saldoPosterior").value(8))
                .andExpect(jsonPath("$.responsavel.id").value(4))
                .andExpect(jsonPath("$.responsavel.nome").value("João Victor"))
                .andExpect(jsonPath("$.motivo").value("Quebra"))
                .andExpect(jsonPath("$.idEvento").value(nullValue()))
                .andExpect(jsonPath("$.criadoEm").value("2026-12-05T15:00:00"));
        verify(estoqueService).registrarMovimento(7, new com.intera.adegaunderground.dto.MovimentoEstoqueRequestDTO(
                com.intera.adegaunderground.entity.TipoMovimentoManual.PERDA, 2, "Quebra"));
    }

    @Test
    void invalidMovementsAreRejected() throws Exception {
        String both = loginAs("estoque@adega.com", PermissaoCodigo.ESTOQUE_PERDAS, PermissaoCodigo.ESTOQUE_AJUSTE);
        for (String body : new String[]{
                "{\"tipo\":\"ENTRADA\",\"quantidade\":1,\"motivo\":\"x\"}",
                "{\"tipo\":\"VENDA\",\"quantidade\":1,\"motivo\":\"x\"}",
                "{\"quantidade\":1,\"motivo\":\"x\"}",
                "{\"tipo\":\"PERDA\",\"motivo\":\"x\"}",
                "{\"tipo\":\"PERDA\",\"quantidade\":1}",
                "{\"tipo\":\"PERDA\",\"quantidade\":1,\"motivo\":\"  \"}",
                "{\"tipo\":\"AJUSTE\",\"quantidade\":1,\"motivo\":\"" + "a".repeat(256) + "\"}"}) {
            mvc.perform(post("/produtos/7/movimentos").header("Authorization", both)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(estoqueService);

        when(estoqueService.registrarMovimento(eq(7), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "maior que o saldo"));
        mvc.perform(post("/produtos/7/movimentos").header("Authorization", both)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"AJUSTE\",\"quantidade\":-50,\"motivo\":\"Contagem\"}"))
                .andExpect(status().isConflict());
    }

    // ---- Dose (BEBIDA_FRACIONADA) ligada à garrafa de origem ----

    private Produto bottle(int id, com.intera.adegaunderground.entity.CategoriaBebida type, int volumeMl) {
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome("Vodka Smirnoff");
        p.setAtivo(true);
        p.setVolumeMl(volumeMl);
        com.intera.adegaunderground.entity.Categoria c = new com.intera.adegaunderground.entity.Categoria();
        c.setCategoria(type);
        p.setCategoria(c);
        when(produtoRepository.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    private void fractionalCategoryExists() {
        com.intera.adegaunderground.entity.Categoria c = new com.intera.adegaunderground.entity.Categoria();
        c.setCategoria(com.intera.adegaunderground.entity.CategoriaBebida.BEBIDA_FRACIONADA);
        when(categoriaRepository.findByCategoria(com.intera.adegaunderground.entity.CategoriaBebida.BEBIDA_FRACIONADA))
                .thenReturn(c);
    }

    private static String doseBody(String price, int volumeMl, String extra) {
        return "{\"nome\":\"Dose Vodka\",\"preco\":" + price + ",\"embalagem\":\"ND\",\"volumeMl\":" + volumeMl
                + ",\"qtdMinima\":0,\"qtdUnidade\":0,\"categoria\":\"BEBIDA_FRACIONADA\"" + extra + "}";
    }

    @Test
    void postCreatesADoseLinkedToItsBottle() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        fractionalCategoryExists();
        Produto vodka = bottle(4, com.intera.adegaunderground.entity.CategoriaBebida.BEBIDA_UNIDADE, 998);
        when(estoqueService.cadastrar(any(Produto.class))).thenAnswer(i -> i.getArgument(0));

        create(editor, doseBody("8.00", 50, ",\"idProdutoPai\":4"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.embalagem").value("ND"))
                .andExpect(jsonPath("$.produtoPai.idProduto").value(4));

        org.mockito.ArgumentCaptor<Produto> saved = org.mockito.ArgumentCaptor.forClass(Produto.class);
        verify(estoqueService).cadastrar(saved.capture());
        org.junit.jupiter.api.Assertions.assertSame(vodka, saved.getValue().getProdutoPai());
    }

    @Test
    void postRejectsDoseWithoutBottleWithWrongBottleOrLargerThanTheBottle() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        fractionalCategoryExists();
        bottle(4, com.intera.adegaunderground.entity.CategoriaBebida.BEBIDA_UNIDADE, 998);
        bottle(9, com.intera.adegaunderground.entity.CategoriaBebida.DIVERSOS, 500);
        stored(2, true); // cadastra a categoria BEBIDA_UNIDADE usada pelo productBody

        create(editor, doseBody("8.00", 50, ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("Dose (BEBIDA_FRACIONADA) precisa da garrafa de origem: informe idProdutoPai."));
        create(editor, doseBody("8.00", 50, ",\"idProdutoPai\":9"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("Garrafa de origem precisa ser da categoria BEBIDA_UNIDADE: Vodka Smirnoff."));
        create(editor, doseBody("8.00", 1000, ",\"idProdutoPai\":4"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Volume da dose (1000 ml) não pode ser maior que o volume da garrafa de origem (998 ml)."));
        create(editor, productBody(",\"idProdutoPai\":4"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Garrafa de origem (idProdutoPai) só pode ser informada para BEBIDA_FRACIONADA."));
        verifyNoInteractions(estoqueService);
    }

    @Test
    void putLinksTheDoseToTheBottle() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        fractionalCategoryExists();
        Produto vodka = bottle(4, com.intera.adegaunderground.entity.CategoriaBebida.BEBIDA_UNIDADE, 998);
        Produto dose = stored(2, true);

        put("/produtos/2", editor, doseBody("12.50", 50, ",\"idProdutoPai\":4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.produtoPai.idProduto").value(4));
        org.junit.jupiter.api.Assertions.assertSame(vodka, dose.getProdutoPai());
    }

    @Test
    void putRejectsADoseLargerThanTheBottle() throws Exception {
        String editor = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_CRIAR);
        fractionalCategoryExists();
        bottle(4, com.intera.adegaunderground.entity.CategoriaBebida.BEBIDA_UNIDADE, 998);
        stored(2, true);

        put("/produtos/2", editor, doseBody("12.50", 1000, ",\"idProdutoPai\":4"))
                .andExpect(status().isBadRequest());
        verify(produtoRepository, never()).save(any());
    }

    @Test
    void paginatedStockExposesTheBottleOfTheDose() throws Exception {
        String viewer = loginAs("estoque@adega.com", PermissaoCodigo.PRODUTOS_VER);
        Produto vodka = bottle(4, com.intera.adegaunderground.entity.CategoriaBebida.BEBIDA_UNIDADE, 998);
        Produto dose = stored(2, true);
        dose.setProdutoPai(vodka);
        when(pagination.findStock(null, 5, "", false)).thenReturn(new com.intera.adegaunderground.dto.CursorPage<>(
                List.of(com.intera.adegaunderground.dto.StockProductDTO.from(dose),
                        com.intera.adegaunderground.dto.StockProductDTO.from(vodka)), null, false, 5));

        mvc.perform(get("/produtos/paginados").header("Authorization", viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].idProdutoPai").value(4))
                .andExpect(jsonPath("$.content[0].nomeProdutoPai").value("Vodka Smirnoff"))
                .andExpect(jsonPath("$.content[0].volumeMlProdutoPai").value(998))
                .andExpect(jsonPath("$.content[1].idProdutoPai").value(nullValue()));
    }
}
