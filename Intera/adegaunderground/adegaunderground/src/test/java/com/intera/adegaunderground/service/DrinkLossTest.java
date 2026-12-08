package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.BaixaDrinkDTO;
import com.intera.adegaunderground.dto.BaixaDrinkRequestDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.ComboRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.repository.UnidadeBebidaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Etapa 5: perda e amostra de DRINK pronto (BaixaDeDrinkService). Saem os ingredientes pela composição: ml das
 * garrafas (sem garrafa virtual) e unidades do saldo (sem ficar negativo). Tudo ou nada.
 */
class DrinkLossTest {
    private BaixaDeDrinkService service;
    private ProdutoRepository products;
    private ComboRepository combos;
    private UnidadeBebidaRepository bottles;
    private MovimentacaoEstoqueService ledger;
    private EstoqueNotifier notifier;
    private EntityManager em;

    private Produto vodka;
    private Produto energy;
    private Produto ice;
    private Produto copao;
    private final List<UnidadeBebida> lockedBottles = new ArrayList<>();

    private static final String MOTIVO = "Drink Copão x2: Copo caiu no balcão";

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        products = mock(ProdutoRepository.class);
        combos = mock(ComboRepository.class);
        bottles = mock(UnidadeBebidaRepository.class);
        ledger = mock(MovimentacaoEstoqueService.class);
        notifier = mock(EstoqueNotifier.class);
        em = mock(EntityManager.class);
        FuncionarioRepository employees = mock(FuncionarioRepository.class);
        service = new BaixaDeDrinkService(products, combos, bottles, employees, ledger, notifier, em);

        Funcionario operator = new Funcionario();
        operator.setIdFuncionario(1);
        operator.setNomeUsuario("João Victor");
        when(employees.findByEmail("operador@adega.com")).thenReturn(Optional.of(operator));
        loginWith(PermissaoCodigo.ESTOQUE_PERDAS);

        when(bottles.save(any(UnidadeBebida.class))).thenAnswer(i -> i.getArgument(0));
        when(bottles.findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(anyInt(), eq(StatusBebida.ABERTO)))
                .thenReturn(Optional.empty());
        when(bottles.findFirstByProduto_IdProdutoAndStatusAndMlAtualGreaterThanOrderByIdUnidadeBebidaAsc(
                anyInt(), eq(StatusBebida.FECHADO), eq(0))).thenReturn(Optional.empty());
        when(bottles.findByProduto_IdProdutoInAndStatusInOrderByIdUnidadeBebidaAsc(anyCollection(), anyCollection()))
                .thenReturn(lockedBottles);

        vodka = product(4, CategoriaBebida.BEBIDA_UNIDADE, 5, 1000);
        energy = product(6, CategoriaBebida.BEBIDA_UNIDADE, 3, 2000);
        ice = product(9, CategoriaBebida.DIVERSOS, 10, 0);
        ice.setNome("Gelo");
        copao = product(11, CategoriaBebida.DRINK, null, null);
        copao.setNome("Copão");
        copao.setQtdMinimo(null);
    }

    private void loginWith(String... permissions) {
        List<SimpleGrantedAuthority> granted = new ArrayList<>();
        for (String p : permissions) {
            granted.add(new SimpleGrantedAuthority(p));
        }
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("operador@adega.com", null, granted));
    }

    private Produto product(int id, CategoriaBebida type, Integer stock, Integer volumeMl) {
        Categoria category = new Categoria();
        category.setCategoria(type);
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome("Produto " + id);
        p.setCategoria(category);
        p.setPreco(BigDecimal.TEN);
        p.setQtdUnidade(stock);
        p.setQtdMinimo(0);
        p.setVolumeMl(volumeMl);
        when(products.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    private static Combo ml(Produto drink, Produto bottle, int ml) {
        Combo c = units(drink, bottle, 1);
        c.setQuantidadeMl(ml);
        return c;
    }

    private static Combo units(Produto drink, Produto component, int quantity) {
        Combo c = new Combo();
        c.setProdutoPai(drink);
        c.setProdutoFilho(component);
        c.setQuantidade(quantity);
        return c;
    }

    /** Garrafa travada na conferência do ml; se ABERTO, também é a primeira que o consumo encontra. */
    private UnidadeBebida bottle(Produto product, int id, StatusBebida status, int current) {
        UnidadeBebida u = new UnidadeBebida();
        u.setIdUnidadeBebida(id);
        u.setProduto(product);
        u.setStatus(status);
        u.setMlInicial(product.getVolumeMl());
        u.setMlAtual(current);
        lockedBottles.add(u);
        if (status == StatusBebida.ABERTO) {
            when(bottles.findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(product.getIdProduto(),
                    StatusBebida.ABERTO)).thenReturn(Optional.of(u));
        }
        return u;
    }

    /** Copão: 40 ml de vodka + 100 ml de energético + 1 gelo (fora de ordem de id, de propósito). */
    private void copaoComposition() {
        when(combos.findByProdutoPai(copao)).thenReturn(List.of(
                units(copao, ice, 1), ml(copao, energy, 100), ml(copao, vodka, 40)));
    }

    private static BaixaDrinkRequestDTO request(TipoSaidaVolume type, int drinks, String reason) {
        return new BaixaDrinkRequestDTO(type, drinks, reason);
    }

    private void assertNothingWritten() {
        verifyNoInteractions(ledger, notifier);
        verify(products, never()).save(any());
        verify(bottles, never()).save(any());
    }

    // ---- a) perda pela composição ----

    @Test
    void lossOfTwoCopaosTakesMlFromTheBottlesAndUnitsOfIce() {
        copaoComposition();
        UnidadeBebida vodkaBottle = bottle(vodka, 50, StatusBebida.ABERTO, 500);
        UnidadeBebida energyBottle = bottle(energy, 60, StatusBebida.ABERTO, 1000);
        ice.setQtdMinimo(9);

        BaixaDrinkDTO r = service.registrar(11, request(TipoSaidaVolume.PERDA, 2, "  Copo caiu no balcão "));

        assertEquals(420, vodkaBottle.getMlAtual());
        assertEquals(800, energyBottle.getMlAtual());
        assertEquals(8, ice.getQtdUnidade());
        assertEquals(5, vodka.getQtdUnidade());
        assertEquals(3, energy.getQtdUnidade());
        // Livros: ml como PERDA com o drink como produto, sem evento, com responsável e motivo formatado.
        InOrder order = inOrder(ledger);
        order.verify(ledger).registrarVolume(vodkaBottle, TipoMovimentoVolume.PERDA, -80, 500, 11, null, 1, MOTIVO);
        order.verify(ledger).registrarVolume(energyBottle, TipoMovimentoVolume.PERDA, -200, 1000, 11, null, 1, MOTIVO);
        order.verify(ledger).registrarEstoque(ice, TipoMovimentoEstoque.PERDA, -2, 10, null, 1, MOTIVO);
        verify(ledger, never()).registrarEstoque(eq(copao), any(), anyInt(), anyInt(), any(), any(), any());
        // Alerta de mínimo só para o gelo (8 <= 9).
        verify(notifier).notificarObservers(ice);
        verifyNoMoreInteractions(notifier);

        assertEquals(11, r.drink().idProduto());
        assertEquals("Copão", r.drink().nome());
        assertEquals("PERDA", r.tipo());
        assertEquals(2, r.quantidade());
        assertEquals("Copo caiu no balcão", r.motivo());
        assertEquals("João Victor", r.responsavel().nome());
        assertNotNull(r.criadoEm());
        assertEquals(List.of(
                new BaixaDrinkDTO.Ingrediente(new BaixaDrinkDTO.ProdutoRef(4, "Produto 4"), "ML", 80, null, null),
                new BaixaDrinkDTO.Ingrediente(new BaixaDrinkDTO.ProdutoRef(6, "Produto 6"), "ML", 200, null, null),
                new BaixaDrinkDTO.Ingrediente(new BaixaDrinkDTO.ProdutoRef(9, "Gelo"), "UNIDADES", 2, 10, 8)),
                r.ingredientes());
    }

    @Test
    void drinkIngredientsAndBottlesAreLockedInAscendingIdOrder() {
        copaoComposition();
        bottle(vodka, 50, StatusBebida.ABERTO, 500);
        bottle(energy, 60, StatusBebida.ABERTO, 1000);

        service.registrar(11, request(TipoSaidaVolume.PERDA, 1, "x"));

        InOrder locks = inOrder(em, bottles);
        locks.verify(em).refresh(vodka, LockModeType.PESSIMISTIC_WRITE);
        locks.verify(em).refresh(energy, LockModeType.PESSIMISTIC_WRITE);
        locks.verify(em).refresh(ice, LockModeType.PESSIMISTIC_WRITE);
        locks.verify(em).refresh(copao, LockModeType.PESSIMISTIC_WRITE);
        locks.verify(bottles).findByProduto_IdProdutoInAndStatusInOrderByIdUnidadeBebidaAsc(
                argThat(ids -> ids.containsAll(List.of(4, 6)) && ids.size() == 2),
                argThat(st -> st.containsAll(List.of(StatusBebida.ABERTO, StatusBebida.FECHADO)) && st.size() == 2));
    }

    // ---- b) amostra ----

    @Test
    void sampleWritesSampleInBothLedgers() {
        copaoComposition();
        UnidadeBebida vodkaBottle = bottle(vodka, 50, StatusBebida.ABERTO, 500);
        UnidadeBebida energyBottle = bottle(energy, 60, StatusBebida.ABERTO, 1000);

        BaixaDrinkDTO r = service.registrar(11, request(TipoSaidaVolume.AMOSTRA, 1, "Degustação"));

        String motivo = "Drink Copão x1: Degustação";
        verify(ledger).registrarVolume(vodkaBottle, TipoMovimentoVolume.AMOSTRA, -40, 500, 11, null, 1, motivo);
        verify(ledger).registrarVolume(energyBottle, TipoMovimentoVolume.AMOSTRA, -100, 1000, 11, null, 1, motivo);
        verify(ledger).registrarEstoque(ice, TipoMovimentoEstoque.AMOSTRA, -1, 10, null, 1, motivo);
        verify(ledger, never()).registrarVolume(any(), eq(TipoMovimentoVolume.PERDA), anyInt(), anyInt(), any(), any(), any(), any());
        assertEquals("AMOSTRA", r.tipo());
    }

    // ---- c) falta de unidades ----

    @Test
    void missingUnitsOfAnIngredientIsAConflictAndNothingIsWritten() {
        copaoComposition();
        UnidadeBebida vodkaBottle = bottle(vodka, 50, StatusBebida.ABERTO, 500);
        bottle(energy, 60, StatusBebida.ABERTO, 1000);
        ice.setQtdUnidade(1);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrar(11, request(TipoSaidaVolume.PERDA, 2, "x")));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains("\"Gelo\" (id 9)"), e.getReason());
        assertTrue(e.getReason().contains("faltam 1"), e.getReason());
        // Nem os ingredientes em ml (ids menores) foram mexidos.
        assertEquals(500, vodkaBottle.getMlAtual());
        assertEquals(1, ice.getQtdUnidade());
        assertNothingWritten();
    }

    // ---- d) falta de ml ----

    @Test
    void missingMlIsAConflictWithoutVirtualBottleAndNothingIsWritten() {
        when(combos.findByProdutoPai(copao)).thenReturn(List.of(ml(copao, vodka, 40), units(copao, ice, 1)));
        UnidadeBebida open = bottle(vodka, 50, StatusBebida.ABERTO, 30);
        bottle(vodka, 51, StatusBebida.FECHADO, 40);   // 30 + 40 = 70 ml < 80 ml

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrar(11, request(TipoSaidaVolume.PERDA, 2, "x")));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains("\"Produto 4\" (id 4)"), e.getReason());
        assertTrue(e.getReason().contains("80 ml"), e.getReason());
        assertTrue(e.getReason().contains("faltam 10 ml"), e.getReason());
        assertEquals(30, open.getMlAtual());
        assertEquals(10, ice.getQtdUnidade());
        assertEquals(5, vodka.getQtdUnidade());
        assertNothingWritten();
    }

    // ---- e) consumo atravessando duas garrafas ----

    @Test
    void consumptionCrossesIntoTheSealedBottleWhichIsOpenedLikeInTheSale() {
        when(combos.findByProdutoPai(copao)).thenReturn(List.of(ml(copao, vodka, 40)));
        UnidadeBebida nearlyEmpty = bottle(vodka, 50, StatusBebida.ABERTO, 30);
        UnidadeBebida sealed = bottle(vodka, 51, StatusBebida.FECHADO, 1000);
        when(bottles.findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(4, StatusBebida.ABERTO))
                .thenReturn(Optional.of(nearlyEmpty), Optional.empty());
        when(bottles.findFirstByProduto_IdProdutoAndStatusAndMlAtualGreaterThanOrderByIdUnidadeBebidaAsc(
                4, StatusBebida.FECHADO, 0)).thenReturn(Optional.of(sealed));
        vodka.setQtdMinimo(4);

        service.registrar(11, request(TipoSaidaVolume.PERDA, 1, "Quebrou"));

        String motivo = "Drink Copão x1: Quebrou";
        assertEquals(0, nearlyEmpty.getMlAtual());
        assertEquals(StatusBebida.ESGOTADA, nearlyEmpty.getStatus());
        assertEquals(StatusBebida.ABERTO, sealed.getStatus());
        assertNotNull(sealed.getAbertaEm());
        assertEquals(990, sealed.getMlAtual());
        assertEquals(4, vodka.getQtdUnidade());
        verify(ledger).registrarVolume(nearlyEmpty, TipoMovimentoVolume.PERDA, -30, 30, 11, null, 1, motivo);
        verify(ledger).registrarEstoque(vodka, TipoMovimentoEstoque.ABERTURA_GARRAFA, -1, 5, null, 1);
        verify(ledger).registrarVolume(sealed, TipoMovimentoVolume.ABERTURA, 0, 1000, null, null, 1);
        verify(ledger).registrarVolume(sealed, TipoMovimentoVolume.PERDA, -10, 1000, 11, null, 1, motivo);
        // Abertura também verifica o estoque mínimo (4 <= 4).
        verify(notifier).notificarObservers(vodka);
    }

    // ---- dose em unidades dentro do drink ----

    @Test
    void doseInUnitsTakesTheMlFromTheBottleOfOrigin() {
        Produto whisky = product(5, CategoriaBebida.BEBIDA_UNIDADE, 2, 1000);
        Produto dose = product(7, CategoriaBebida.BEBIDA_FRACIONADA, 0, 50);
        dose.setProdutoPai(whisky);
        when(combos.findByProdutoPai(copao)).thenReturn(List.of(units(copao, dose, 1)));
        UnidadeBebida whiskyBottle = bottle(whisky, 70, StatusBebida.ABERTO, 300);

        BaixaDrinkDTO r = service.registrar(11, request(TipoSaidaVolume.PERDA, 2, "x"));

        assertEquals(200, whiskyBottle.getMlAtual());
        assertEquals(0, dose.getQtdUnidade());
        verify(ledger).registrarVolume(whiskyBottle, TipoMovimentoVolume.PERDA, -100, 300, 7, null, 1, "Drink Copão x2: x");
        verify(ledger, never()).registrarEstoque(any(), any(), anyInt(), anyInt(), any(), any(), any());
        verify(em).refresh(whisky, LockModeType.PESSIMISTIC_WRITE);
        assertEquals(List.of(new BaixaDrinkDTO.Ingrediente(new BaixaDrinkDTO.ProdutoRef(7, "Produto 7"), "ML", 100,
                null, null)), r.ingredientes());
    }

    // ---- f) 400 / 404 ----

    @Test
    void productThatIsNotADrinkIsABadRequest() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.registrar(4, request(TipoSaidaVolume.PERDA, 1, "x")));
        assertTrue(e.getMessage().contains("não é um DRINK"), e.getMessage());
        assertNothingWritten();
    }

    @Test
    void drinkWithoutCompositionIsABadRequest() {
        when(combos.findByProdutoPai(copao)).thenReturn(List.of());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.registrar(11, request(TipoSaidaVolume.PERDA, 1, "x")));
        assertTrue(e.getMessage().startsWith("Drink sem composição cadastrada"), e.getMessage());
        assertNothingWritten();
    }

    @Test
    void deletedIngredientIsABadRequest() {
        copaoComposition();
        bottle(vodka, 50, StatusBebida.ABERTO, 500);
        energy.setNome("Energético");
        energy.setAtivo(false);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.registrar(11, request(TipoSaidaVolume.PERDA, 1, "x")));
        assertTrue(e.getMessage().contains("\"Energético\" (id 6)"), e.getMessage());
        assertNothingWritten();
    }

    @Test
    void mlIngredientWithoutVolumeIsABadRequest() {
        copaoComposition();
        vodka.setVolumeMl(0);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.registrar(11, request(TipoSaidaVolume.PERDA, 1, "x")));
        assertTrue(e.getMessage().contains("\"Produto 4\" (id 4)"), e.getMessage());
        vodka.setVolumeMl(null);
        assertThrows(IllegalArgumentException.class,
                () -> service.registrar(11, request(TipoSaidaVolume.PERDA, 1, "x")));
        assertNothingWritten();
    }

    @Test
    void unknownProductIsNotFound() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrar(99, request(TipoSaidaVolume.PERDA, 1, "x")));
        assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode());
        assertNothingWritten();
    }

    // ---- g) permissão ----

    @Test
    void withoutTheLossPermissionIsForbidden() {
        copaoComposition();
        loginWith(PermissaoCodigo.ESTOQUE_AJUSTE, PermissaoCodigo.ESTOQUE_VER);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrar(11, request(TipoSaidaVolume.AMOSTRA, 1, "x")));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        verifyNoInteractions(products, combos, em);
        assertNothingWritten();
    }

    // ---- motivo do livro ----

    @Test
    void ledgerReasonIsCutToTheColumnSize() {
        String reason = BaixaDeDrinkService.motivoDoLivro(copao, 3, "a".repeat(255));
        assertEquals(255, reason.length());
        assertTrue(reason.startsWith("Drink Copão x3: aaa"), reason);
        assertEquals("Drink Copão x3: Quebra", BaixaDeDrinkService.motivoDoLivro(copao, 3, "Quebra"));
    }
}
