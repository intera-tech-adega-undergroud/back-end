package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.config.GlobalExceptionHandler;
import com.intera.adegaunderground.dto.StockProductDTO;
import com.intera.adegaunderground.entity.Categoria;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Embalagem;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.repository.CategoriaRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cadastro da dose (BEBIDA_FRACIONADA) ligada à garrafa de origem pelo POST/PUT /produtos. */
class FractionalProductRegistrationTest {

    private MockMvc mvc;
    private ProdutoRepository products;
    private CategoriaRepository categories;

    @BeforeEach
    void setUp() {
        products = mock(ProdutoRepository.class);
        categories = mock(CategoriaRepository.class);
        ProdutoController controller = new ProdutoController();
        ReflectionTestUtils.setField(controller, "produtoRepository", products);
        ReflectionTestUtils.setField(controller, "categoriaRepository", categories);
        ReflectionTestUtils.setField(controller, "estoqueService", new com.intera.adegaunderground.service.EstoqueService(
                products, mock(com.intera.adegaunderground.service.MovimentacaoEstoqueService.class),
                mock(com.intera.adegaunderground.repository.FuncionarioRepository.class),
                mock(com.intera.adegaunderground.observer.EstoqueNotifier.class),
                mock(com.intera.adegaunderground.repository.CursorQueryRepository.class)));
        when(products.save(any(Produto.class))).thenAnswer(i -> i.getArgument(0));
        for (CategoriaBebida type : CategoriaBebida.values()) {
            when(categories.findByCategoria(type)).thenReturn(category(type));
        }
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private static Categoria category(CategoriaBebida type) {
        Categoria c = new Categoria();
        c.setIdCategoria(type.ordinal() + 1);
        c.setCategoria(type);
        return c;
    }

    private Produto stored(int id, String name, CategoriaBebida type, Integer volumeMl, Boolean active) {
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome(name);
        p.setPreco(new BigDecimal("8.00"));
        p.setCategoria(category(type));
        p.setVolumeMl(volumeMl);
        p.setAtivo(active);
        p.setEmbalagem(Embalagem.GARRAFA);
        when(products.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    private Produto vodkaBottle() {
        return stored(4, "Vodka Smirnoff", CategoriaBebida.BEBIDA_UNIDADE, 998, true);
    }

    private static String body(String category, int volumeMl, String extra) {
        return """
                {"nome":"Dose Vodka Smirnoff","preco":8.00,"embalagem":"ND","volumeMl":%d,
                 "qtdMinima":0,"qtdUnidade":0,"categoria":"%s"%s}
                """.formatted(volumeMl, category, extra);
    }

    private static String dose(int volumeMl, String extra) {
        return body("BEBIDA_FRACIONADA", volumeMl, extra);
    }

    private ResultActions create(String json) throws Exception {
        return mvc.perform(post("/produtos").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions update(int id, String json) throws Exception {
        return mvc.perform(put("/produtos/" + id).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Produto savedProduct() {
        ArgumentCaptor<Produto> captor = ArgumentCaptor.forClass(Produto.class);
        verify(products).save(captor.capture());
        return captor.getValue();
    }

    // ---- POST ----

    @Test
    void doseWithPackagingNdIsCreatedLinkedToTheBottle() throws Exception {
        Produto bottle = vodkaBottle();

        create(dose(50, ",\"idProdutoPai\":4"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.embalagem").value("ND"))
                .andExpect(jsonPath("$.produtoPai.idProduto").value(4));

        Produto saved = savedProduct();
        assertSame(bottle, saved.getProdutoPai());
        assertEquals(Embalagem.ND, saved.getEmbalagem());
        assertEquals(50, saved.getVolumeMl());
    }

    @Test
    void doseAsLargeAsTheWholeBottleIsAccepted() throws Exception {
        vodkaBottle();

        create(dose(998, ",\"idProdutoPai\":4")).andExpect(status().isCreated());
    }

    @Test
    void doseWithoutBottleIsRejected() throws Exception {
        create(dose(50, ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("Dose (BEBIDA_FRACIONADA) precisa da garrafa de origem: informe idProdutoPai."));
        verify(products, never()).save(any());
    }

    @Test
    void doseWithoutVolumeIsRejected() throws Exception {
        vodkaBottle();

        create(dose(0, ",\"idProdutoPai\":4"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Dose (BEBIDA_FRACIONADA) precisa de volume (volumeMl) maior que zero."));
        verify(products, never()).save(any());
    }

    @Test
    void bottleThatDoesNotExistIsRejected() throws Exception {
        when(products.findById(999)).thenReturn(Optional.empty());

        create(dose(50, ",\"idProdutoPai\":999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Garrafa de origem não encontrada: 999."));
        verify(products, never()).save(any());
    }

    @Test
    void inactiveBottleIsRejected() throws Exception {
        stored(4, "Vodka Smirnoff", CategoriaBebida.BEBIDA_UNIDADE, 998, false);

        create(dose(50, ",\"idProdutoPai\":4"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Garrafa de origem está excluída (inativa): Vodka Smirnoff. Reative-a ou escolha outra."));
        verify(products, never()).save(any());
    }

    @Test
    void bottleFromAnotherCategoryIsRejected() throws Exception {
        stored(7, "Dose Gin", CategoriaBebida.BEBIDA_FRACIONADA, 50, true);
        stored(8, "Copão", CategoriaBebida.DRINK, 200, true);

        for (int id : new int[]{7, 8}) {
            create(dose(50, ",\"idProdutoPai\":" + id))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith(
                            "Garrafa de origem precisa ser da categoria BEBIDA_UNIDADE")));
        }
        verify(products, never()).save(any());
    }

    @Test
    void bottleWithoutVolumeIsRejected() throws Exception {
        stored(4, "Vodka Smirnoff", CategoriaBebida.BEBIDA_UNIDADE, null, true);
        stored(5, "Red Label", CategoriaBebida.BEBIDA_UNIDADE, 0, true);

        for (int id : new int[]{4, 5}) {
            create(dose(50, ",\"idProdutoPai\":" + id))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith(
                            "Garrafa de origem precisa ter volume (volumeMl) maior que zero")));
        }
        verify(products, never()).save(any());
    }

    @Test
    void doseLargerThanTheBottleIsRejected() throws Exception {
        vodkaBottle();

        create(dose(999, ",\"idProdutoPai\":4"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Volume da dose (999 ml) não pode ser maior que o volume da garrafa de origem (998 ml)."));
        verify(products, never()).save(any());
    }

    @Test
    void bottleOnANonFractionalCategoryIsRejected() throws Exception {
        vodkaBottle();

        for (String type : new String[]{"BEBIDA_UNIDADE", "DIVERSOS", "DRINK", "COMBO"}) {
            create(body(type, 200, ",\"idProdutoPai\":4"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(
                            "Garrafa de origem (idProdutoPai) só pode ser informada para BEBIDA_FRACIONADA."));
        }
        verify(products, never()).save(any());
    }

    @Test
    void nonFractionalProductWithoutBottleIsCreatedAsBefore() throws Exception {
        create(body("BEBIDA_UNIDADE", 350, "")).andExpect(status().isCreated());

        assertNull(savedProduct().getProdutoPai());
    }

    // ---- DRINK: volume opcional (o drink é definido pela composição) ----

    private static String drinkWithoutVolume(String extra) {
        return """
                {"nome":"Copão Cavalo de Troia","preco":25.00,"embalagem":"ND",
                 "qtdMinima":0,"qtdUnidade":0,"categoria":"DRINK"%s}
                """.formatted(extra);
    }

    @Test
    void drinkWithoutVolumeWithPackagingNdAndZeroStockIsCreated() throws Exception {
        create(drinkWithoutVolume(""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.embalagem").value("ND"));

        Produto saved = savedProduct();
        assertNull(saved.getVolumeMl());
        assertNull(saved.getProdutoPai());
        assertEquals(0, saved.getQtdUnidade());
    }

    @Test
    void drinkWithZeroVolumeIsCreated() throws Exception {
        create(body("DRINK", 0, "")).andExpect(status().isCreated());

        assertEquals(0, savedProduct().getVolumeMl());
    }

    @Test
    void drinkWithBottleIsRejected() throws Exception {
        vodkaBottle();

        create(drinkWithoutVolume(",\"idProdutoPai\":4"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Garrafa de origem (idProdutoPai) só pode ser informada para BEBIDA_FRACIONADA."));
        verify(products, never()).save(any());
    }

    @Test
    void negativeVolumeIsStillRejectedForDrink() throws Exception {
        create(body("DRINK", -1, "")).andExpect(status().isBadRequest());
        verify(products, never()).save(any());
    }

    @Test
    void volumeIsStillRequiredOutsideDrink() throws Exception {
        create("""
                {"nome":"Gelo","preco":4.00,"embalagem":"ND","qtdMinima":0,"qtdUnidade":0,"categoria":"DIVERSOS"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Informe o volume (volumeMl, em ml; use 0 quando não se aplica)."));
        verify(products, never()).save(any());
    }

    @Test
    void putOnADrinkCanClearTheVolume() throws Exception {
        Produto drink = stored(8, "Copão", CategoriaBebida.DRINK, 200, true);
        drink.setPreco(new BigDecimal("25.00"));

        update(8, drinkWithoutVolume("")).andExpect(status().isOk());

        assertNull(drink.getVolumeMl());
    }

    // ---- PUT ----

    @Test
    void putLinksTheDoseToANewBottle() throws Exception {
        vodkaBottle();
        Produto other = stored(5, "Vodka Absolut", CategoriaBebida.BEBIDA_UNIDADE, 1000, true);
        Produto doseProduct = stored(20, "Dose Vodka Smirnoff", CategoriaBebida.BEBIDA_FRACIONADA, 50, true);

        update(20, dose(50, ",\"idProdutoPai\":5")).andExpect(status().isOk());

        assertSame(other, doseProduct.getProdutoPai());
    }

    @Test
    void putRejectsInvalidBottleAndChangesNothing() throws Exception {
        Produto bottle = vodkaBottle();
        stored(8, "Copão", CategoriaBebida.DRINK, 200, true);
        Produto doseProduct = stored(20, "Dose Vodka Smirnoff", CategoriaBebida.BEBIDA_FRACIONADA, 50, true);
        doseProduct.setProdutoPai(bottle);

        update(20, dose(50, "")).andExpect(status().isBadRequest());
        update(20, dose(50, ",\"idProdutoPai\":8")).andExpect(status().isBadRequest());
        update(20, dose(1000, ",\"idProdutoPai\":4")).andExpect(status().isBadRequest());
        update(20, dose(50, ",\"idProdutoPai\":20"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A dose não pode ser a sua própria garrafa de origem."));

        assertSame(bottle, doseProduct.getProdutoPai());
        assertEquals(50, doseProduct.getVolumeMl());
        verify(products, never()).save(any());
    }

    @Test
    void putOnADrinkKeepsTheExistingLinkFromTheSeed() throws Exception {
        Produto bottle = vodkaBottle();
        Produto drink = stored(8, "Copão", CategoriaBebida.DRINK, 200, true);
        drink.setProdutoPai(bottle);

        update(8, body("DRINK", 200, "")).andExpect(status().isOk());

        assertSame(bottle, drink.getProdutoPai());
    }

    // ---- StockProductDTO ----

    @Test
    void stockDtoExposesTheBottleOfTheDose() {
        Produto bottle = vodkaBottle();
        Produto doseProduct = stored(20, "Dose Vodka Smirnoff", CategoriaBebida.BEBIDA_FRACIONADA, 50, true);
        doseProduct.setProdutoPai(bottle);

        StockProductDTO dto = StockProductDTO.from(doseProduct);

        assertEquals(4, dto.idProdutoPai());
        assertEquals("Vodka Smirnoff", dto.nomeProdutoPai());
        assertEquals(998, dto.volumeMlProdutoPai());
    }

    @Test
    void stockDtoWithoutBottleHasNullBottleFields() {
        StockProductDTO dto = StockProductDTO.from(vodkaBottle());

        assertNull(dto.idProdutoPai());
        assertNull(dto.nomeProdutoPai());
        assertNull(dto.volumeMlProdutoPai());
    }
}
