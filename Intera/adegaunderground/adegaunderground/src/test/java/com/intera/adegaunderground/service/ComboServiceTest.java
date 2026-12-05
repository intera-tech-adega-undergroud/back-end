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
        assertEquals(new ComboDTO.ComponenteComboDTO(5, "Vodka", "BEBIDA_UNIDADE", null, 1), dto.componentes().get(0));
        assertEquals(new ComboDTO.ComponenteComboDTO(6, "Gelo", "DIVERSOS", true, 2), dto.componentes().get(1));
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

        ComboDTO dto = service.substituirComponentes(30, body(new Item(6, 2), new Item(5, 1)));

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
                body(new Item(30, 1)),                      // o próprio combo
                body(new Item(31, 1)),                      // combo dentro de combo
                body(new Item(7, 1)),                       // componente excluído
                body(new Item(5, 1), new Item(5, 2)),       // repetido
                body(new Item(5, 1), new Item(99, 1)))) {   // componente inexistente
            assertThrows(IllegalArgumentException.class, () -> service.substituirComponentes(30, dto));
        }
        verify(combos, never()).apagarComponentes(anyInt());
        verify(combos, never()).saveAll(any());
    }

    @Test
    void putOnAMissingProductOrANonComboFails() {
        when(products.findParaMovimentar(99)).thenReturn(Optional.empty());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.substituirComponentes(99, body(new Item(5, 1))));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());

        product(5, "Vodka", CategoriaBebida.BEBIDA_UNIDADE, true);
        product(6, "Gelo", CategoriaBebida.DIVERSOS, true);
        assertThrows(IllegalArgumentException.class, () -> service.substituirComponentes(5, body(new Item(6, 1))));
        verify(combos, never()).apagarComponentes(anyInt());
    }
}
