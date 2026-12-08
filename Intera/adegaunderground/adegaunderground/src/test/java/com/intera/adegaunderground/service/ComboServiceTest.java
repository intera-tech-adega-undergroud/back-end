package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.ComboDTO;
import com.intera.adegaunderground.dto.ComboLinhaDTO;
import com.intera.adegaunderground.dto.ComponentesComboRequestDTO;
import com.intera.adegaunderground.dto.ComponentesComboRequestDTO.Item;
import com.intera.adegaunderground.entity.Categoria;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Combo;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.repository.ComboRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/** D-P: leitura enxuta do combo e substituição validada da composição. */
class ComboServiceTest {
    private ComboRepository combos;
    private ProdutoRepository products;
    private ComboService service;

    @BeforeEach
    void setUp() {
        combos = mock(ComboRepository.class);
        products = mock(ProdutoRepository.class);
        service = new ComboService(combos, products);
    }

    private Produto product(int id, String nome, CategoriaBebida categoria, Boolean ativo) {
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome(nome);
        p.setPreco(new BigDecimal("10.00"));
        p.setAtivo(ativo);
        Categoria c = new Categoria();
        c.setCategoria(categoria);
        p.setCategoria(c);
        when(products.findById(id)).thenReturn(Optional.of(p));
        when(products.findParaMovimentar(id)).thenReturn(Optional.of(p));
        return p;
    }

    private static Combo line(Produto pai, Produto filho, int qtd) {
        Combo c = new Combo();
        c.setProdutoPai(pai);
        c.setProdutoFilho(filho);
        c.setQuantidade(qtd);
        return c;
    }

    private static ComponentesComboRequestDTO body(Item... items) {
        return new ComponentesComboRequestDTO(List.of(items));
    }

    @Test
    void getReturnsTheComboWithItsComponents() {
        Produto combo = product(30, "Combo Gelo + Vodka", CategoriaBebida.COMBO, true);
        Produto vodka = product(5, "Vodka", CategoriaBebida.BEBIDA_UNIDADE, null);
        Produto gelo = product(6, "Gelo", CategoriaBebida.DIVERSOS, true);
        when(combos.componentes(30)).thenReturn(List.of(line(combo, vodka, 1), line(combo, gelo, 2)));

        ComboDTO dto = service.buscar(30);

        assertEquals(30, dto.idCombo());
        assertEquals("Combo Gelo + Vodka", dto.nome());
        assertEquals(new BigDecimal("10.00"), dto.preco());
        assertEquals(2, dto.componentes().size());
        assertEquals(new ComboDTO.ComponenteComboDTO(5, "Vodka", "BEBIDA_UNIDADE", null, 1, null), dto.componentes().get(0));
        assertEquals(new ComboDTO.ComponenteComboDTO(6, "Gelo", "DIVERSOS", true, 2, null), dto.componentes().get(1));
    }

    @Test
    void getErrors() {
        when(products.findById(99)).thenReturn(Optional.empty());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.buscar(99));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());

        product(5, "Vodka", CategoriaBebida.BEBIDA_UNIDADE, true);
        assertThrows(IllegalArgumentException.class, () -> service.buscar(5));
        verify(combos, never()).componentes(anyInt());
    }

    @Test
    void listKeepsTheOldFieldNames() {
        Produto combo = product(30, "Combo", CategoriaBebida.COMBO, true);
        Produto vodka = product(5, "Vodka", CategoriaBebida.BEBIDA_UNIDADE, true);
        when(combos.listar()).thenReturn(List.of(line(combo, vodka, 1)));

        List<ComboLinhaDTO> rows = service.listar();

        assertEquals(30, rows.get(0).produtoPai().idProduto());
        assertEquals("COMBO", rows.get(0).produtoPai().categoria().categoria());
        assertEquals(5, rows.get(0).produtoFilho().idProduto());
        assertEquals(1, rows.get(0).quantidade());
    }

    @Test
    void putLocksTheComboDeletesTheOldListAndSavesTheNewOne() {
        Produto combo = product(30, "Combo", CategoriaBebida.COMBO, false);
        product(6, "Gelo", CategoriaBebida.DIVERSOS, true);
        product(5, "Vodka", CategoriaBebida.BEBIDA_FRACIONADA, null);

        ComboDTO dto = service.substituirComponentes(30, body(new Item(6, 2, null), new Item(5, 1, null)));

        InOrder order = inOrder(products, combos);
        order.verify(products).findParaMovimentar(30);
        order.verify(combos).apagarComponentes(30);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Combo>> saved = ArgumentCaptor.forClass(List.class);
        order.verify(combos).saveAll(saved.capture());
        assertEquals(2, saved.getValue().size());
        assertSame(combo, saved.getValue().get(0).getProdutoPai());
        assertEquals(List.of(5, 6), dto.componentes().stream().map(ComboDTO.ComponenteComboDTO::idProduto).toList());
        assertEquals(List.of(1, 2), dto.componentes().stream().map(ComboDTO.ComponenteComboDTO::quantidade).toList());
        assertFalse(dto.ativo());
        verify(products, never()).findById(30);
    }

    @Test
    void invalidCompositionsAreRejectedWithoutTouchingTheCurrentOne() {
        product(30, "Combo", CategoriaBebida.COMBO, true);
        product(31, "Outro combo", CategoriaBebida.COMBO, true);
        product(5, "Vodka", CategoriaBebida.BEBIDA_UNIDADE, true);
        product(7, "Excluído", CategoriaBebida.BEBIDA_UNIDADE, false);
        when(products.findById(99)).thenReturn(Optional.empty());

        for (ComponentesComboRequestDTO dto : List.of(
                body(new Item(30, 1, null)),                      // o próprio combo
                body(new Item(31, 1, null)),                      // combo dentro de combo
                body(new Item(7, 1, null)),                       // componente excluído
                body(new Item(5, 1, null), new Item(5, 2, null)),       // repetido
                body(new Item(5, 1, null), new Item(99, 1, null)))) {   // componente inexistente
            assertThrows(IllegalArgumentException.class, () -> service.substituirComponentes(30, dto));
        }
        verify(combos, never()).apagarComponentes(anyInt());
        verify(combos, never()).saveAll(any());
    }

    @Test
    void putOnAMissingProductOrANonComboFails() {
        when(products.findParaMovimentar(99)).thenReturn(Optional.empty());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.substituirComponentes(99, body(new Item(5, 1, null))));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());

        product(5, "Vodka", CategoriaBebida.BEBIDA_UNIDADE, true);
        product(6, "Gelo", CategoriaBebida.DIVERSOS, true);
        assertThrows(IllegalArgumentException.class, () -> service.substituirComponentes(5, body(new Item(6, 1, null))));
        verify(combos, never()).apagarComponentes(anyInt());
    }

    // ---- DRINK: composição com linhas em ml e em unidades ----

    private Produto bottle(int id, String nome, Integer volumeMl, CategoriaBebida categoria) {
        Produto p = product(id, nome, categoria, true);
        p.setVolumeMl(volumeMl);
        return p;
    }

    @SuppressWarnings("unchecked")
    private List<Combo> savedLines() {
        ArgumentCaptor<List<Combo>> saved = ArgumentCaptor.forClass(List.class);
        verify(combos).saveAll(saved.capture());
        return saved.getValue();
    }

    private void assertRejected(int owner, ComponentesComboRequestDTO dto, String messageStart) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.substituirComponentes(owner, dto));
        assertTrue(ex.getMessage().startsWith(messageStart), ex.getMessage());
    }

    @Test
    void drinkAcceptsAMixedCompositionOfMlAndUnits() {
        Produto drink = product(40, "Copão Cavalo de Troia", CategoriaBebida.DRINK, true);
        bottle(4, "Vodka Smirnoff", 998, CategoriaBebida.BEBIDA_UNIDADE);
        product(6, "Energético Monster", CategoriaBebida.BEBIDA_UNIDADE, true);
        product(9, "Gelo de Coco", CategoriaBebida.DIVERSOS, true);

        // Na linha em ml a quantidade é ignorada (gravada como 1).
        ComboDTO dto = service.substituirComponentes(40,
                body(new Item(4, 3, 50), new Item(6, 1, null), new Item(9, 2, null)));

        List<Combo> lines = savedLines();
        assertEquals(3, lines.size());
        assertSame(drink, lines.get(0).getProdutoPai());
        assertEquals(40, dto.idCombo());
        assertEquals(new ComboDTO.ComponenteComboDTO(4, "Vodka Smirnoff", "BEBIDA_UNIDADE", true, 1, 50),
                dto.componentes().get(0));
        assertEquals(new ComboDTO.ComponenteComboDTO(6, "Energético Monster", "BEBIDA_UNIDADE", true, 1, null),
                dto.componentes().get(1));
        assertEquals(new ComboDTO.ComponenteComboDTO(9, "Gelo de Coco", "DIVERSOS", true, 2, null),
                dto.componentes().get(2));
    }

    @Test
    void drinkMlLineWithoutQuantityIsSavedAsOneUnit() {
        product(40, "Copão", CategoriaBebida.DRINK, true);
        bottle(4, "Vodka Smirnoff", 998, CategoriaBebida.BEBIDA_UNIDADE);

        service.substituirComponentes(40, body(new Item(4, null, 60)));

        Combo line = savedLines().get(0);
        assertEquals(1, line.getQuantidade());
        assertEquals(60, line.getQuantidadeMl());
    }

    @Test
    void editingADrinkReplacesTheWholeComposition() {
        product(40, "Copão", CategoriaBebida.DRINK, true);
        bottle(4, "Vodka Smirnoff", 998, CategoriaBebida.BEBIDA_UNIDADE);

        service.substituirComponentes(40, body(new Item(4, null, 75)));

        InOrder order = inOrder(combos);
        order.verify(combos).apagarComponentes(40);
        order.verify(combos).saveAll(any());
    }

    @Test
    void invalidDrinkCompositionsAreRejectedWithoutTouchingTheCurrentOne() {
        product(40, "Copão", CategoriaBebida.DRINK, true);
        product(41, "Outro drink", CategoriaBebida.DRINK, true);
        product(31, "Combo", CategoriaBebida.COMBO, true);
        bottle(4, "Vodka Smirnoff", 998, CategoriaBebida.BEBIDA_UNIDADE);
        bottle(5, "Garrafa sem volume", null, CategoriaBebida.BEBIDA_UNIDADE);
        bottle(8, "Garrafa volume zero", 0, CategoriaBebida.BEBIDA_UNIDADE);
        bottle(9, "Gelo de Coco", null, CategoriaBebida.DIVERSOS);
        bottle(7, "Dose Vodka", 50, CategoriaBebida.BEBIDA_FRACIONADA);
        product(12, "Garrafa excluída", CategoriaBebida.BEBIDA_UNIDADE, false).setVolumeMl(1000);

        // ml em DIVERSOS e em dose
        assertRejected(40, body(new Item(9, null, 100)),
                "Ingrediente em ml precisa ser uma garrafa (BEBIDA_UNIDADE): \"Gelo de Coco\" (id 9)");
        assertRejected(40, body(new Item(7, null, 50)), "Ingrediente em ml precisa ser uma garrafa");
        // ml em garrafa sem volume
        assertRejected(40, body(new Item(5, null, 50)),
                "A garrafa \"Garrafa sem volume\" (id 5) não tem volume (volumeMl) cadastrado");
        assertRejected(40, body(new Item(8, null, 50)), "A garrafa \"Garrafa volume zero\" (id 8) não tem volume");
        // ml = 0 ou negativo
        assertRejected(40, body(new Item(4, null, 0)), "quantidadeMl de \"Vodka Smirnoff\" (id 4) deve ser maior que zero.");
        assertRejected(40, body(new Item(4, null, -10)), "quantidadeMl de \"Vodka Smirnoff\" (id 4) deve ser maior");
        // garrafa inativa
        assertRejected(40, body(new Item(12, null, 50)), "O componente \"Garrafa excluída\" (id 12) está excluído");
        // drink e combo como componente
        assertRejected(40, body(new Item(41, 1, null)), "O componente \"Outro drink\" (id 41) é um drink");
        assertRejected(40, body(new Item(31, 1, null)), "O componente \"Combo\" (id 31) é um combo");
        // repetido (mesmo produto em ml e em unidades), auto-referência e quantidade inválida
        assertRejected(40, body(new Item(4, null, 50), new Item(4, 1, null)), "O componente id 4 aparece mais de uma vez");
        assertRejected(40, body(new Item(40, 1, null)), "O drink não pode ser componente dele mesmo.");
        assertRejected(40, body(new Item(4, 0, null)), "Informe a quantidade (maior que zero)");

        verify(combos, never()).apagarComponentes(anyInt());
        verify(combos, never()).saveAll(any());
    }

    @Test
    void comboRejectsMlLinesAndDrinkComponents() {
        product(30, "Combo", CategoriaBebida.COMBO, true);
        bottle(4, "Vodka Smirnoff", 998, CategoriaBebida.BEBIDA_UNIDADE);
        product(40, "Copão", CategoriaBebida.DRINK, true);

        assertRejected(30, body(new Item(4, 1, 50)), "quantidadeMl só pode ser informada na composição de DRINK");
        assertRejected(30, body(new Item(40, 1, null)), "O componente \"Copão\" (id 40) é um drink");
        verify(combos, never()).saveAll(any());
    }

    @Test
    void getReturnsTheDrinkWithMlPerIngredient() {
        Produto drink = product(40, "Copão", CategoriaBebida.DRINK, true);
        Produto vodka = bottle(4, "Vodka Smirnoff", 998, CategoriaBebida.BEBIDA_UNIDADE);
        Produto gelo = product(9, "Gelo de Coco", CategoriaBebida.DIVERSOS, true);
        Combo ml = line(drink, vodka, 1);
        ml.setQuantidadeMl(50);
        when(combos.componentes(40)).thenReturn(List.of(ml, line(drink, gelo, 2)));

        ComboDTO dto = service.buscar(40);

        assertEquals(new ComboDTO.ComponenteComboDTO(4, "Vodka Smirnoff", "BEBIDA_UNIDADE", true, 1, 50),
                dto.componentes().get(0));
        assertEquals(new ComboDTO.ComponenteComboDTO(9, "Gelo de Coco", "DIVERSOS", true, 2, null),
                dto.componentes().get(1));
    }

    @Test
    void listShowsMlOnDrinkLines() {
        Produto drink = product(40, "Copão", CategoriaBebida.DRINK, true);
        Produto vodka = bottle(4, "Vodka Smirnoff", 998, CategoriaBebida.BEBIDA_UNIDADE);
        Combo ml = line(drink, vodka, 1);
        ml.setQuantidadeMl(50);
        when(combos.listar()).thenReturn(List.of(ml));

        ComboLinhaDTO row = service.listar().get(0);

        assertEquals("DRINK", row.produtoPai().categoria().categoria());
        assertEquals(1, row.quantidade());
        assertEquals(50, row.quantidadeMl());
    }
}
