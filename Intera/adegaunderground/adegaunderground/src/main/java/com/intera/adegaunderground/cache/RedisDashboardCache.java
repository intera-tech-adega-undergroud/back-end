package com.intera.adegaunderground.cache;

import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Adapter Redis do cache do dashboard (cache-aside, TTL curto, fail-open).
 * <ul>
 *   <li>Chave: {@code adega:dashboard:<cache>:v1:<chave>} (v1 = formato do valor; mudar o DTO de forma incompatível
 *   pede v2).</li>
 *   <li>Valor: JSON do DTO pelo {@link JacksonJsonRedisSerializer} (Jackson 3, Spring Data Redis 4) com o
 *   {@link JsonMapper} da aplicação e o tipo concreto informado: sem informação de tipo no JSON, sem
 *   desserialização polimórfica.</li>
 *   <li>Falha do Redis (leitura ou escrita): WARN chave=valor e cálculo direto no banco (BYPASS). Valor ilegível no
 *   cache: tratado como MISS (recalcula e sobrescreve). Erro do banco (no {@code calcular}) sobe normalmente.</li>
 *   <li>Header {@value CacheStatus#HEADER} (HIT, MISS, BYPASS) na resposta da requisição atual, quando houver.</li>
 * </ul>
 */
@Component
public class RedisDashboardCache implements DashboardCache {

    static final String PREFIXO = "adega:dashboard:";
    static final String VERSAO = "v1";
    private static final int SCAN_COUNT = 500;

    private static final Logger logger = LoggerFactory.getLogger(RedisDashboardCache.class);

    private final RedisTemplate<String, byte[]> redis;
    private final ObjectMapper mapper;
    private final boolean habilitado;
    private final Duration ttl;
    private final Map<Class<?>, JacksonJsonRedisSerializer<?>> serializadores = new ConcurrentHashMap<>();

    @Autowired
    public RedisDashboardCache(@Qualifier("dashboardCacheRedisTemplate") RedisTemplate<String, byte[]> redis,
                               JsonMapper mapper,
                               @Value("${adega.cache.enabled:true}") boolean habilitado,
                               @Value("${adega.cache.dashboard.ttl-seconds:30}") long ttlSegundos) {
        this(redis, (ObjectMapper) mapper, habilitado, Duration.ofSeconds(Math.max(1, ttlSegundos)));
    }

    RedisDashboardCache(RedisTemplate<String, byte[]> redis, ObjectMapper mapper, boolean habilitado, Duration ttl) {
        this.redis = redis;
        this.mapper = mapper;
        this.habilitado = habilitado;
        this.ttl = ttl;
    }

    static String chaveRedis(String cache, String chave) {
        return PREFIXO + cache + ":" + VERSAO + ":" + chave;
    }

    @Override
    public <T> T obterOuCalcular(String cache, String chave, Class<T> tipo, Supplier<T> calcular) {
        if (!habilitado) {
            marcar(CacheStatus.BYPASS);
            return calcular.get();
        }
        String chaveRedis = chaveRedis(cache, chave);
        JacksonJsonRedisSerializer<T> serializer = serializer(tipo);

        byte[] guardado;
        try {
            guardado = redis.opsForValue().get(chaveRedis);
        } catch (RuntimeException e) {
            avisar("leitura", cache, chaveRedis, e);
            marcar(CacheStatus.BYPASS);
            return calcular.get();
        }

        if (guardado != null) {
            try {
                T valor = serializer.deserialize(guardado);
                if (valor != null) {
                    marcar(CacheStatus.HIT);
                    return valor;
                }
            } catch (RuntimeException e) {
                logger.warn("cache_valor_invalido cache={} chave={} erro={} mensagem={}",
                        cache, chaveRedis, e.getClass().getSimpleName(), e.getMessage());
            }
        }

        T valor = calcular.get();
        CacheStatus status = CacheStatus.MISS;
        try {
            redis.opsForValue().set(chaveRedis, serializer.serialize(valor), ttl);
        } catch (RuntimeException e) {
            avisar("escrita", cache, chaveRedis, e);
            status = CacheStatus.BYPASS;
        }
        marcar(status);
        return valor;
    }

    /** Remove as chaves de um cache com SCAN (não bloqueia o Redis como KEYS) e DEL só do prefixo desse cache. */
    @Override
    public void limpar(String cache) {
        if (!habilitado) {
            return;
        }
        ScanOptions opcoes = ScanOptions.scanOptions().match(PREFIXO + cache + ":*").count(SCAN_COUNT).build();
        List<String> chaves = new ArrayList<>();
        try (Cursor<String> cursor = redis.scan(opcoes)) {
            cursor.forEachRemaining(chaves::add);
        }
        if (!chaves.isEmpty()) {
            redis.delete(chaves);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> JacksonJsonRedisSerializer<T> serializer(Class<T> tipo) {
        return (JacksonJsonRedisSerializer<T>) serializadores.computeIfAbsent(tipo,
                t -> new JacksonJsonRedisSerializer<>(mapper, t));
    }

    private static void avisar(String operacao, String cache, String chave, RuntimeException e) {
        logger.warn("cache_indisponivel operacao={} cache={} chave={} acao=consulta_banco erro={} mensagem={}",
                operacao, cache, chave, e.getClass().getSimpleName(), e.getMessage());
    }

    /** Header na resposta da requisição atual; fora de uma requisição HTTP não faz nada. */
    private static void marcar(CacheStatus status) {
        RequestAttributes atributos = RequestContextHolder.getRequestAttributes();
        if (atributos instanceof ServletRequestAttributes servlet) {
            HttpServletResponse response = servlet.getResponse();
            if (response != null && !response.isCommitted()) {
                response.setHeader(CacheStatus.HEADER, status.name());
            }
        }
    }
}
