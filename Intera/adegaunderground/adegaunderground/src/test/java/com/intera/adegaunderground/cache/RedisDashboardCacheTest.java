package com.intera.adegaunderground.cache;

import com.intera.adegaunderground.dto.EscopoDashboardDTO;
import com.intera.adegaunderground.dto.MaisVendidosDashboardDTO;
import com.intera.adegaunderground.dto.PontoSerieDashboardDTO;
import com.intera.adegaunderground.dto.ProdutoMaisVendidoDTO;
import com.intera.adegaunderground.dto.RankingVendedoresDashboardDTO;
import com.intera.adegaunderground.dto.ResumoVendasDashboardDTO;
import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.dto.VendedorRankingDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Cache-aside do dashboard com o Redis simulado (Mockito): HIT, MISS, BYPASS, valor ilegível e serialização. */
class RedisDashboardCacheTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Duration TTL = Duration.ofSeconds(30);
    private static final String CHAVE = "inicio=2026-12-04:fim=2026-12-04:escopo=LOJA:idCaixa=-";
    private static final String CHAVE_REDIS = "adega:dashboard:resumo:v1:" + CHAVE;

    private RedisTemplate<String, byte[]> redis;
    private ValueOperations<String, byte[]> valores;
    private MockHttpServletResponse response;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(RedisTemplate.class);
        valores = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valores);
        response = new MockHttpServletResponse();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest(), response));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private RedisDashboardCache cache(boolean habilitado) {
        return new RedisDashboardCache(redis, MAPPER, habilitado, TTL);
    }

    private static byte[] json(Object valor) {
        return new JacksonJsonRedisSerializer<>(MAPPER, Object.class).serialize(valor);
    }

    @Test
    void hitDevolveDoCacheSemChamarOSupplier() {
        ResumoVendasDashboardDTO guardado = resumo();
        when(valores.get(CHAVE_REDIS)).thenReturn(json(guardado));
        @SuppressWarnings("unchecked")
        Supplier<ResumoVendasDashboardDTO> banco = mock(Supplier.class);

        ResumoVendasDashboardDTO lido = cache(true).obterOuCalcular(DashboardCache.RESUMO, CHAVE,
                ResumoVendasDashboardDTO.class, banco);

        assertEquals(guardado, lido);
        verifyNoInteractions(banco);
        verify(valores, never()).set(anyString(), any(), any(Duration.class));
        assertEquals("HIT", response.getHeader(CacheStatus.HEADER));
    }

    @Test
    void missCalculaGravaComTtlEDevolve() {
        ResumoVendasDashboardDTO calculado = resumo();
        AtomicInteger chamadas = new AtomicInteger();

        ResumoVendasDashboardDTO lido = cache(true).obterOuCalcular(DashboardCache.RESUMO, CHAVE,
                ResumoVendasDashboardDTO.class, () -> {
                    chamadas.incrementAndGet();
                    return calculado;
                });

        assertSame(calculado, lido);
        assertEquals(1, chamadas.get());
        verify(valores).set(eq(CHAVE_REDIS), any(byte[].class), eq(TTL));
        assertEquals("MISS", response.getHeader(CacheStatus.HEADER));
    }

    @Test
    void falhaNaLeituraVaiAoBancoSemGravar() {
        when(valores.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis fora do ar"));

        ResumoVendasDashboardDTO lido = cache(true).obterOuCalcular(DashboardCache.RESUMO, CHAVE,
                ResumoVendasDashboardDTO.class, RedisDashboardCacheTest::resumo);

        assertEquals(resumo(), lido);
        verify(valores, never()).set(anyString(), any(), any(Duration.class));
        assertEquals("BYPASS", response.getHeader(CacheStatus.HEADER));
    }

    @Test
    void falhaNaEscritaDevolveOValorDoBanco() {
        doThrow(new RedisConnectionFailureException("timeout")).when(valores).set(anyString(), any(), any(Duration.class));

        ResumoVendasDashboardDTO lido = cache(true).obterOuCalcular(DashboardCache.RESUMO, CHAVE,
                ResumoVendasDashboardDTO.class, RedisDashboardCacheTest::resumo);

        assertEquals(resumo(), lido);
        assertEquals("BYPASS", response.getHeader(CacheStatus.HEADER));
    }

    @Test
    void cacheDesligadoNaoTocaNoRedis() {
        ResumoVendasDashboardDTO lido = cache(false).obterOuCalcular(DashboardCache.RESUMO, CHAVE,
                ResumoVendasDashboardDTO.class, RedisDashboardCacheTest::resumo);

        assertEquals(resumo(), lido);
        verifyNoInteractions(redis);
        assertEquals("BYPASS", response.getHeader(CacheStatus.HEADER));
    }

    @Test
    void cacheDesligadoNaoLimpaNada() {
        cache(false).limpar(DashboardCache.RESUMO);
        verifyNoInteractions(redis);
    }

    @Test
    void valorIlegivelViraMissERecalcula() {
        when(valores.get(CHAVE_REDIS)).thenReturn("{formato-antigo".getBytes(StandardCharsets.UTF_8));

        ResumoVendasDashboardDTO lido = cache(true).obterOuCalcular(DashboardCache.RESUMO, CHAVE,
                ResumoVendasDashboardDTO.class, RedisDashboardCacheTest::resumo);

        assertEquals(resumo(), lido);
        verify(valores).set(eq(CHAVE_REDIS), any(byte[].class), eq(TTL));
        assertEquals("MISS", response.getHeader(CacheStatus.HEADER));
    }

    @Test
    void valorDeOutroFormatoViraMiss() {
        // JSON válido, mas de outro tipo (ex.: versão antiga do DTO sem campos obrigatórios em formato errado).
        when(valores.get(CHAVE_REDIS)).thenReturn("[1,2,3]".getBytes(StandardCharsets.UTF_8));

        ResumoVendasDashboardDTO lido = cache(true).obterOuCalcular(DashboardCache.RESUMO, CHAVE,
                ResumoVendasDashboardDTO.class, RedisDashboardCacheTest::resumo);

        assertEquals(resumo(), lido);
        assertEquals("MISS", response.getHeader(CacheStatus.HEADER));
    }

    @Test
    void erroDoBancoSobeNormalmente() {
        assertThrows(IllegalStateException.class, () -> cache(true).obterOuCalcular(DashboardCache.RESUMO, CHAVE,
                ResumoVendasDashboardDTO.class, () -> {
                    throw new IllegalStateException("banco");
                }));
        verify(valores, never()).set(anyString(), any(), any(Duration.class));
    }

    @Test
    void foraDeRequisicaoHttpFuncionaSemHeader() {
        RequestContextHolder.resetRequestAttributes();
        assertEquals(resumo(), cache(true).obterOuCalcular(DashboardCache.RESUMO, CHAVE,
                ResumoVendasDashboardDTO.class, RedisDashboardCacheTest::resumo));
    }

    @Test
    @SuppressWarnings("unchecked")
    void limparApagaSoAsChavesDoCache() {
        Cursor<String> cursor = mock(Cursor.class);
        doAnswer(inv -> {
            java.util.function.Consumer<String> c = inv.getArgument(0);
            c.accept("adega:dashboard:resumo:v1:a");
            c.accept("adega:dashboard:resumo:v1:b");
            return null;
        }).when(cursor).forEachRemaining(any());
        when(redis.scan(any(ScanOptions.class))).thenReturn(cursor);

        cache(true).limpar(DashboardCache.RESUMO);

        verify(redis).scan(argThat((ScanOptions o) -> "adega:dashboard:resumo:*".equals(o.getPattern())));
        verify(redis).delete(List.of("adega:dashboard:resumo:v1:a", "adega:dashboard:resumo:v1:b"));
        verify(cursor).close();
    }

    // ---- ida e volta da serialização (mesmo serializer e tipo concreto do adapter) ----

    private static <T> T idaEVolta(T valor, Class<T> tipo) {
        JacksonJsonRedisSerializer<T> serializer = new JacksonJsonRedisSerializer<>(MAPPER, tipo);
        return serializer.deserialize(serializer.serialize(valor));
    }

    @Test
    void serializacaoDoResumoPreservaTudo() {
        ResumoVendasDashboardDTO original = resumo();
        ResumoVendasDashboardDTO lido = idaEVolta(original, ResumoVendasDashboardDTO.class);

        assertEquals(original, lido);
        assertEquals(2, lido.faturamentoBruto().scale());
        assertEquals(new BigDecimal("150.50"), lido.faturamentoBruto());
        assertEquals(new BigDecimal("100.00"), lido.coberturaCusto());
        assertEquals(LocalDate.of(2026, 12, 4), lido.dataInicio());
        assertEquals(LocalDateTime.of(2026, 12, 4, 13, 0), lido.serie().get(1).inicio());
        assertEquals(new BigDecimal("0.50"), lido.serie().get(1).devolucoes());
        assertNull(lido.formasPagamento().get(0).troco());
        assertNull(lido.escopo().idCaixa());
    }

    @Test
    void serializacaoDoResumoComNulosDoLucro() {
        ResumoVendasDashboardDTO original = new ResumoVendasDashboardDTO(new EscopoDashboardDTO("CAIXA", 7),
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, 0, 0, 0, List.of(), BigDecimal.ZERO, BigDecimal.ZERO, "DIA", List.of());
        assertEquals(original, idaEVolta(original, ResumoVendasDashboardDTO.class));
    }

    @Test
    void serializacaoDosMaisVendidos() {
        MaisVendidosDashboardDTO original = new MaisVendidosDashboardDTO(new EscopoDashboardDTO("CAIXA", 3),
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4), 10, List.of(
                new ProdutoMaisVendidoDTO(1, "Heineken 600ml", "BEBIDA_UNIDADE", 12, new BigDecimal("143.40")),
                new ProdutoMaisVendidoDTO(null, null, null, -1, new BigDecimal("0.10"))));
        MaisVendidosDashboardDTO lido = idaEVolta(original, MaisVendidosDashboardDTO.class);
        assertEquals(original, lido);
        assertEquals(2, lido.produtos().get(0).valor().scale());
    }

    @Test
    void serializacaoDoRanking() {
        RankingVendedoresDashboardDTO original = new RankingVendedoresDashboardDTO(new EscopoDashboardDTO("LOJA", null),
                LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 4), "QUANTIDADE", 5, List.of(
                new VendedorRankingDTO(2, "João Victor", true, 7, new BigDecimal("320.00"),
                        new BigDecimal("20.00"), new BigDecimal("300.00")),
                new VendedorRankingDTO(9, "Desativado", false, 0, BigDecimal.ZERO,
                        new BigDecimal("5.50"), new BigDecimal("-5.50"))));
        RankingVendedoresDashboardDTO lido = idaEVolta(original, RankingVendedoresDashboardDTO.class);
        assertEquals(original, lido);
        assertFalse(lido.vendedores().get(1).ativo());
    }

    @Test
    void jsonNaoCarregaInformacaoDeTipo() {
        String texto = new String(json(resumo()), StandardCharsets.UTF_8);
        assertFalse(texto.contains("@class"), texto);
        assertTrue(texto.contains("\"dataInicio\":\"2026-12-04\""), texto);
    }

    static ResumoVendasDashboardDTO resumo() {
        return new ResumoVendasDashboardDTO(new EscopoDashboardDTO("LOJA", null),
                LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 4),
                new BigDecimal("150.50"), new BigDecimal("0.50"), new BigDecimal("150.00"),
                3, 5, 1,
                List.of(new TotalFormaPagamentoDTO("PIX", "Pix", false, false, 2L, new BigDecimal("100.00"), null),
                        new TotalFormaPagamentoDTO("DINHEIRO", "Dinheiro", true, false, 1L,
                                new BigDecimal("40.50"), new BigDecimal("9.50"))),
                new BigDecimal("10.00"), BigDecimal.ZERO.setScale(2), "HORA",
                List.of(new PontoSerieDashboardDTO(LocalDateTime.of(2026, 12, 4, 12, 0), 1,
                                new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("50.00")),
                        new PontoSerieDashboardDTO(LocalDateTime.of(2026, 12, 4, 13, 0), 2,
                                new BigDecimal("100.50"), new BigDecimal("0.50"), new BigDecimal("100.00"))),
                4, new BigDecimal("100.00"), new BigDecimal("62.35"));
    }
}
