package com.intera.adegaunderground.service;

import com.intera.adegaunderground.cache.DashboardCache;
import com.intera.adegaunderground.dto.MaisVendidosDashboardDTO;
import com.intera.adegaunderground.dto.RankingVendedoresDashboardDTO;
import com.intera.adegaunderground.dto.ResumoVendasDashboardDTO;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.DashboardQueryRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Integração DashboardService + cache: chaves com parâmetros resolvidos e posse conferida antes do cache. */
class DashboardServiceCacheTest {

    /** Cache falso que só registra as chaves e calcula (sem Redis). */
    static class CacheGravador implements DashboardCache {
        final List<String> chaves = new ArrayList<>();

        @Override
        public <T> T obterOuCalcular(String cache, String chave, Class<T> tipo, Supplier<T> calcular) {
            chaves.add(cache + "|" + chave);
            return calcular.get();
        }

        @Override
        public void limpar(String cache) {
        }
    }

    private DashboardQueryRepository queries;
    private CaixaRepository registers;
    private FuncionarioRepository employees;
    private CacheGravador cache;
    private DashboardService service;

    @BeforeEach
    void setUp() {
        queries = mock(DashboardQueryRepository.class);
        registers = mock(CaixaRepository.class);
        employees = mock(FuncionarioRepository.class);
        cache = new CacheGravador();
        Clock today = Clock.fixed(Instant.parse("2026-12-04T15:00:00Z"), ZoneId.of("America/Sao_Paulo"));
        service = new DashboardService(queries, registers, employees, today, cache);
        when(queries.vendas(any(), any(), any())).thenReturn(new Object[]{0L, BigDecimal.ZERO});
        when(queries.devolucoes(any(), any(), any())).thenReturn(BigDecimal.ZERO);
        when(queries.semDivisaoRegistrada(any(), any(), any())).thenReturn(BigDecimal.ZERO);
        when(queries.formasPagamento(any(), any(), any())).thenReturn(List.of());
        loginWith("junior@adega.com", PermissaoCodigo.VENDAS_HISTORICO, PermissaoCodigo.CAIXA_ABRIR_FECHAR);
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    private static void loginWith(String email, String... permissoes) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(email, null,
                Arrays.stream(permissoes).map(SimpleGrantedAuthority::new).toList()));
    }

    private Caixa caixaDe(int idCaixa, int idResponsavel) {
        Funcionario dono = new Funcionario();
        dono.setIdFuncionario(idResponsavel);
        Caixa caixa = new Caixa();
        caixa.setIdCaixa(idCaixa);
        caixa.setResponsavel(dono);
        when(registers.findById(idCaixa)).thenReturn(Optional.of(caixa));
        return caixa;
    }

    @Test
    void periodoNuloViraADataDeHojeNaChave() {
        service.resumoVendas(null, null, null, null);
        service.maisVendidos(null, null, null, null, null);
        service.rankingVendedores(null, null, null, null, null, null);

        assertEquals(List.of(
                "resumo|inicio=2026-12-04:fim=2026-12-04:escopo=LOJA:idCaixa=-",
                "mais-vendidos|inicio=2026-12-04:fim=2026-12-04:escopo=LOJA:idCaixa=-:limite=10",
                "ranking-vendedores|inicio=2026-12-04:fim=2026-12-04:escopo=LOJA:idCaixa=-:limite=10:ordem=FATURAMENTO"),
                cache.chaves);
    }

    @Test
    void hojeExplicitoEImplicitoUsamAMesmaChave() {
        service.resumoVendas(null, null, null, null);
        service.resumoVendas(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 4), "loja", null);
        assertEquals(cache.chaves.get(0), cache.chaves.get(1));
    }

    @Test
    void chavesDiferentesParaEscopoCaixaPeriodoELimite() {
        caixaDe(1, 10);
        caixaDe(2, 10);
        LocalDate d1 = LocalDate.of(2026, 12, 1);
        LocalDate d4 = LocalDate.of(2026, 12, 4);

        service.resumoVendas(d1, d4, null, null);
        service.resumoVendas(d1, d4, "CAIXA", 1);
        service.resumoVendas(d1, d4, "CAIXA", 2);
        service.resumoVendas(d4, d4, null, null);
        service.maisVendidos(d1, d4, null, null, 10);
        service.maisVendidos(d1, d4, null, null, 20);
        service.maisVendidos(d1, d4, "CAIXA", 1, 10);
        service.rankingVendedores(d1, d4, null, null, 10, "FATURAMENTO");
        service.rankingVendedores(d1, d4, null, null, 10, "quantidade");
        service.rankingVendedores(d1, d4, null, null, 5, "FATURAMENTO");

        assertEquals(cache.chaves.size(), new HashSet<>(cache.chaves).size(), cache.chaves.toString());
        assertTrue(cache.chaves.contains(
                "resumo|inicio=2026-12-01:fim=2026-12-04:escopo=CAIXA:idCaixa=2"));
        assertTrue(cache.chaves.contains(
                "ranking-vendedores|inicio=2026-12-01:fim=2026-12-04:escopo=LOJA:idCaixa=-:limite=10:ordem=QUANTIDADE"));
    }

    @Test
    void semPosseDoCaixaRecebe403SemConsultarOCache() {
        caixaDe(5, 10);
        Funcionario outro = new Funcionario();
        outro.setIdFuncionario(99);
        when(employees.findByEmail("joao@adega.com")).thenReturn(Optional.of(outro));
        loginWith("joao@adega.com", PermissaoCodigo.VENDAS_HISTORICO);

        assertThrows(ResponseStatusException.class, () -> service.resumoVendas(null, null, "CAIXA", 5));
        assertThrows(ResponseStatusException.class, () -> service.maisVendidos(null, null, "CAIXA", 5, null));
        assertTrue(cache.chaves.isEmpty());
    }

    @Test
    void donoDoCaixaEGestorAutorizadosLeemAMesmaChave() {
        caixaDe(5, 10);
        service.resumoVendas(null, null, "CAIXA", 5);           // gestor (caixa_abrir_fechar)

        Funcionario dono = new Funcionario();
        dono.setIdFuncionario(10);
        when(employees.findByEmail("joao@adega.com")).thenReturn(Optional.of(dono));
        loginWith("joao@adega.com", PermissaoCodigo.VENDAS_HISTORICO);
        service.resumoVendas(null, null, "CAIXA", 5);           // dono do caixa

        // O resultado não depende de quem chama (só a autorização, feita antes): mesma chave, sem id do usuário.
        assertEquals(cache.chaves.get(0), cache.chaves.get(1));
    }

    @Test
    void validacaoInvalidaNaoConsultaOCache() {
        assertThrows(IllegalArgumentException.class, () -> service.maisVendidos(null, null, null, null, 0));
        assertThrows(IllegalArgumentException.class, () -> service.rankingVendedores(null, null, "CAIXA", 1, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.resumoVendas(LocalDate.of(2026, 12, 4), null, null, null));
        assertTrue(cache.chaves.isEmpty());
        verifyNoInteractions(queries);
    }

    @Test
    void hitDoCacheNaoConsultaOBanco() {
        DashboardCache sempreHit = new DashboardCache() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T obterOuCalcular(String c, String k, Class<T> tipo, Supplier<T> calcular) {
                if (tipo == ResumoVendasDashboardDTO.class) return (T) mock(ResumoVendasDashboardDTO.class);
                if (tipo == MaisVendidosDashboardDTO.class) return (T) mock(MaisVendidosDashboardDTO.class);
                return (T) mock(RankingVendedoresDashboardDTO.class);
            }

            @Override
            public void limpar(String c) {
            }
        };
        DashboardService comHit = new DashboardService(queries, registers, employees,
                Clock.fixed(Instant.parse("2026-12-04T15:00:00Z"), ZoneId.of("America/Sao_Paulo")), sempreHit);

        assertNotNull(comHit.resumoVendas(null, null, null, null));
        assertNotNull(comHit.maisVendidos(null, null, null, null, null));
        assertNotNull(comHit.rankingVendedores(null, null, null, null, null, null));
        verifyNoInteractions(queries);
    }
}
