package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.PrecoPromocionalDTO;
import com.intera.adegaunderground.dto.PromocaoDTO;
import com.intera.adegaunderground.dto.PromocaoRequestDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.repository.CategoriaRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.repository.PromocaoRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

/** Promoções (item 16, D-Q = 1): Strategy dos benefícios, regra de escolha e cadastro. */
class PromotionTest {
    // Relógio fixo: 2026-12-05 12:00 em São Paulo.
    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 12, 0);

    private PromocaoRepository promotions;
    private ProdutoRepository products;
    private CategoriaRepository categories;
    private FuncionarioRepository employees;
    private BeneficiosPromocao benefits;
    private PromocaoAplicador applier;
    private PromocaoService service;
    private Funcionario junior;
    private Produto beer;
    private Categoria beerCategory;

    @BeforeEach
    void setUp() {
        promotions = mock(PromocaoRepository.class);
        products = mock(ProdutoRepository.class);
        categories = mock(CategoriaRepository.class);
        employees = mock(FuncionarioRepository.class);
        benefits = new BeneficiosPromocao(List.of(new PercentualBeneficio(), new ValorBeneficio()));
        applier = new PromocaoAplicador(promotions, benefits);
        service = new PromocaoService(promotions, products, categories, employees, benefits, applier,
                Clock.fixed(NOW.atZone(SP).toInstant(), SP));
        junior = new Funcionario();
        junior.setIdFuncionario(3);
        junior.setNomeUsuario("Junior");
        when(employees.findByEmail("junior@adega.com")).thenReturn(Optional.of(junior));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("junior@adega.com", null, List.of()));
        when(promotions.save(any(Promocao.class))).thenAnswer(i -> {
            Promocao p = i.getArgument(0);
            if (p.getIdPromocao() == null) p.setIdPromocao(40);
            return p;
        });

        beerCategory = new Categoria();
        ReflectionTestUtils.setField(beerCategory, "idCategoria", 1);
        beerCategory.setCategoria(CategoriaBebida.BEBIDA_UNIDADE);
        when(categories.findByIdCategoria(1)).thenReturn(Optional.of(beerCategory));
        beer = new Produto();
        beer.setIdProduto(7);
        beer.setNome("Cerveja");
        beer.setPreco(new BigDecimal("9.99"));
        beer.setCategoria(beerCategory);
        beer.setAtivo(true);
        when(products.findById(7)).thenReturn(Optional.of(beer));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static Promocao promo(int id, AlvoPromocao target, Produto product, Categoria category, String type,
                                  String value, LocalDateTime start, LocalDateTime end, boolean active) {
        Promocao p = new Promocao();
        p.setIdPromocao(id);
        p.setNome("Promo " + id);
        p.setAlvo(target);
        p.setProduto(product);
        p.setCategoria(category);
        p.setTipoBeneficio(type);
        p.setValor(new BigDecimal(value));
        p.setInicioVigencia(start);
        p.setFimVigencia(end);
        p.setAtivo(active);
        return p;
    }

    private Promocao productPromo(int id, String type, String value) {
        return promo(id, AlvoPromocao.PRODUTO, beer, null, type, value, NOW.minusDays(1), NOW.plusDays(1), true);
    }

    private static PromocaoRequestDTO request(String target, Integer idProduct, Integer idCategory, String type,
                                              String value, LocalDateTime start, LocalDateTime end) {
        return new PromocaoRequestDTO(" Semana da cerveja ", target, idProduct, idCategory, type,
                new BigDecimal(value), start, end);
    }

    private static void assertStatus(HttpStatus expected, org.junit.jupiter.api.function.Executable action) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, action).getStatusCode());
    }

    // ---- Strategy ----

    @Test
    void eachBenefitTypeHasItsOwnStrategyAndValidation() {
        assertInstanceOf(PercentualBeneficio.class, benefits.de("percentual"));
        assertInstanceOf(ValorBeneficio.class, benefits.de("VALOR"));
        assertThrows(IllegalArgumentException.class, () -> benefits.de("LEVE_3_PAGUE_2"));
        assertThrows(IllegalStateException.class,
                () -> new BeneficiosPromocao(List.of(new ValorBeneficio(), new ValorBeneficio())));

        BeneficioPromocao percent = benefits.de("PERCENTUAL");
        percent.validarValor(new BigDecimal("100"));
        assertThrows(IllegalArgumentException.class, () -> percent.validarValor(new BigDecimal("100.01")));
        assertThrows(IllegalArgumentException.class, () -> percent.validarValor(BigDecimal.ZERO));
        assertEquals(new BigDecimal("1.00"), percent.descontoPorUnidade(new BigDecimal("9.99"), BigDecimal.TEN));
        // HALF_UP por unidade: 15% de 2,50 = 0,375 → 0,38.
        assertEquals(new BigDecimal("0.38"), percent.descontoPorUnidade(new BigDecimal("2.50"), new BigDecimal("15")));

        BeneficioPromocao value = benefits.de("VALOR");
        assertThrows(IllegalArgumentException.class, () -> value.validarValor(new BigDecimal("0.00")));
        assertEquals(new BigDecimal("1.50"), value.descontoPorUnidade(new BigDecimal("9.99"), new BigDecimal("1.5")));
    }

    // ---- Escolha ----

    @Test
    void sameLevelPicksTheBiggestDiscountPerUnitAndTiesGoToTheOldest() {
        Map<Integer, PromocaoAplicador.PrecoItem> r = applier.calcular(List.of(beer), List.of(
                productPromo(9, "VALOR", "1.00"),
                productPromo(8, "PERCENTUAL", "20"),     // 2,00 por unidade: vence
                productPromo(5, "VALOR", "2.00")), NOW);  // empata com a 8 e é mais antiga: vence
        assertEquals(5, r.get(7).promocao().getIdPromocao());
        assertEquals(new BigDecimal("7.99"), r.get(7).precoUnitario());
    }

    @Test
    void onlyActivePromotionsInsideTheHalfOpenPeriodCount() {
        Promocao inactive = promo(1, AlvoPromocao.PRODUTO, beer, null, "VALOR", "3.00", NOW.minusDays(1), NOW.plusDays(1), false);
        Promocao future = promo(2, AlvoPromocao.PRODUTO, beer, null, "VALOR", "3.00", NOW.plusSeconds(1), NOW.plusDays(1), true);
        Promocao endsNow = promo(3, AlvoPromocao.PRODUTO, beer, null, "VALOR", "3.00", NOW.minusDays(1), NOW, true);
        assertTrue(applier.calcular(List.of(beer), List.of(inactive, future, endsNow), NOW).isEmpty());

        Promocao startsNow = promo(4, AlvoPromocao.PRODUTO, beer, null, "VALOR", "1.00", NOW, NOW.plusDays(1), true);
        assertEquals(4, applier.calcular(List.of(beer), List.of(startsNow), NOW).get(7).promocao().getIdPromocao());
    }

    @Test
    void categoryPromotionAppliesWhenTheProductHasNoneAndZeroDiscountIsIgnored() {
        Promocao category = promo(1, AlvoPromocao.CATEGORIA, null, beerCategory, "PERCENTUAL", "50",
                NOW.minusDays(1), NOW.plusDays(1), true);
        // 50% de 9,99 = 4,995 → desconto 5,00 (HALF_UP por unidade) → preço 4,99.
        assertEquals(new BigDecimal("4.99"), applier.calcular(List.of(beer), List.of(category), NOW).get(7).precoUnitario());

        beer.setPreco(new BigDecimal("0.10"));
        Promocao tiny = productPromo(2, "PERCENTUAL", "1");   // 1% de 0,10 = 0,001 → 0,00: ignorada
        assertTrue(applier.calcular(List.of(beer), List.of(tiny), NOW).isEmpty());
    }

    @Test
    void theSaleQueryIsCalledOnceWithProductsAndCategories() {
        when(promotions.vigentesPara(anyCollection(), anyCollection(), any())).thenReturn(List.of());
        assertTrue(applier.precos(List.of(beer), NOW).isEmpty());
        verify(promotions).vigentesPara(java.util.Set.of(7), java.util.Set.of(1), NOW);
    }

    // ---- Cadastro ----

    @Test
    void createStoresTheCreatorTrimmedNameAndNormalizedCodes() {
        PromocaoDTO dto = service.criar(request("produto", 7, null, "percentual", "10",
                NOW, NOW.plusDays(7)));

        assertEquals(40, dto.id());
        assertEquals("Semana da cerveja", dto.nome());
        assertEquals("PRODUTO", dto.alvo());
        assertEquals(7, dto.idProduto());
        assertEquals("Cerveja", dto.produto());
        assertEquals("PERCENTUAL", dto.tipoBeneficio());
        assertTrue(dto.ativo());
        assertTrue(dto.vigente());
        assertEquals(3, dto.idCriador());
        assertEquals(NOW, dto.criadoEm());
    }

    @Test
    void invalidPromotionsAreRejected() {
        LocalDateTime start = NOW, end = NOW.plusDays(1);
        assertThrows(IllegalArgumentException.class, () -> service.criar(request("PRODUTO", null, null, "VALOR", "1", start, end)));
        assertThrows(IllegalArgumentException.class, () -> service.criar(request("PRODUTO", 7, 1, "VALOR", "1", start, end)));
        assertThrows(IllegalArgumentException.class, () -> service.criar(request("CATEGORIA", 7, null, "VALOR", "1", start, end)));
        assertThrows(IllegalArgumentException.class, () -> service.criar(request("MARCA", 7, null, "VALOR", "1", start, end)));
        assertThrows(IllegalArgumentException.class, () -> service.criar(request("PRODUTO", 7, null, "BRINDE", "1", start, end)));
        assertThrows(IllegalArgumentException.class, () -> service.criar(request("PRODUTO", 7, null, "PERCENTUAL", "101", start, end)));
        assertThrows(IllegalArgumentException.class, () -> service.criar(request("PRODUTO", 7, null, "VALOR", "1", start, start)));
        assertThrows(IllegalArgumentException.class, () -> service.criar(request("PRODUTO", 7, null, "VALOR", "1", end, start)));

        when(products.findById(99)).thenReturn(Optional.empty());
        assertStatus(HttpStatus.NOT_FOUND, () -> service.criar(request("PRODUTO", 99, null, "VALOR", "1", start, end)));
        when(categories.findByIdCategoria(99)).thenReturn(Optional.empty());
        assertStatus(HttpStatus.NOT_FOUND, () -> service.criar(request("CATEGORIA", null, 99, "VALOR", "1", start, end)));
        beer.setAtivo(false);
        assertStatus(HttpStatus.CONFLICT, () -> service.criar(request("PRODUTO", 7, null, "VALOR", "1", start, end)));

        verify(promotions, never()).save(any());
    }

    @Test
    void updateReplacesTheDataAndActivationChecksTheProduct() {
        Promocao existing = productPromo(12, "VALOR", "1.00");
        existing.setCriador(junior);
        when(promotions.buscar(12)).thenReturn(Optional.of(existing));

        PromocaoDTO updated = service.atualizar(12, request("CATEGORIA", null, 1, "PERCENTUAL", "15",
                NOW.plusDays(1), NOW.plusDays(2)));
        assertEquals("CATEGORIA", updated.alvo());
        assertNull(updated.idProduto());
        assertEquals(1, updated.idCategoria());
        assertEquals("BEBIDA_UNIDADE", updated.categoria());
        assertFalse(updated.vigente());   // começa amanhã
        assertEquals(3, updated.idCriador());

        Promocao ofProduct = productPromo(13, "VALOR", "1.00");
        ofProduct.setAtivo(false);
        when(promotions.buscar(13)).thenReturn(Optional.of(ofProduct));
        beer.setAtivo(false);
        assertStatus(HttpStatus.CONFLICT, () -> service.alterarAtivo(13, true));
        beer.setAtivo(true);
        assertTrue(service.alterarAtivo(13, true).ativo());
        assertFalse(service.alterarAtivo(13, false).ativo());

        when(promotions.buscar(404)).thenReturn(Optional.empty());
        assertStatus(HttpStatus.NOT_FOUND, () -> service.alterarAtivo(404, true));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.detalhar(404));
    }

    @Test
    void listingPassesTheFiltersAndTheServerClock() {
        when(promotions.listar(true, NOW, 7, null)).thenReturn(List.of(productPromo(12, "VALOR", "1.00")));
        List<PromocaoDTO> list = service.listar(true, 7, null);
        assertEquals(1, list.size());
        assertTrue(list.get(0).vigente());
        service.listar(null, null, 1);
        verify(promotions).listar(false, NOW, null, 1);
    }

    @Test
    void currentPromotionalPricesUseTheSameRuleAsTheSale() {
        Produto chips = new Produto();
        chips.setIdProduto(8);
        chips.setNome("Amendoim");
        chips.setPreco(new BigDecimal("5.00"));
        chips.setCategoria(beerCategory);
        chips.setAtivo(true);
        Promocao forBeer = productPromo(12, "VALOR", "1.00");
        Promocao forCategory = promo(13, AlvoPromocao.CATEGORIA, null, beerCategory, "PERCENTUAL", "50",
                NOW.minusDays(1), NOW.plusDays(1), true);
        when(promotions.vigentes(NOW)).thenReturn(List.of(forBeer, forCategory));
        when(products.alvosDePromocao(java.util.Set.of(7), java.util.Set.of(1))).thenReturn(List.of(beer, chips));

        List<PrecoPromocionalDTO> prices = service.vigentes(null);

        assertEquals(List.of("Amendoim", "Cerveja"), prices.stream().map(PrecoPromocionalDTO::produto).toList());
        assertEquals(new BigDecimal("2.50"), prices.get(0).precoPromocional());
        assertEquals(13, prices.get(0).idPromocao());
        assertEquals(new BigDecimal("8.99"), prices.get(1).precoPromocional());   // produto vence a categoria
        assertEquals(12, prices.get(1).idPromocao());
        assertEquals(new BigDecimal("9.99"), prices.get(1).precoCheio());
        assertEquals(new BigDecimal("1.00"), prices.get(1).descontoPorUnidade());

        assertEquals(1, service.vigentes(8).size());
        when(promotions.vigentes(NOW)).thenReturn(List.of());
        assertTrue(service.vigentes(null).isEmpty());
    }
}
