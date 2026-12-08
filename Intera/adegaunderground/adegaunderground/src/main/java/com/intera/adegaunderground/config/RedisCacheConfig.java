package com.intera.adegaunderground.config;

import io.lettuce.core.ClientOptions;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;

/**
 * Redis do cache do dashboard. Conexão (host, porta, senha, timeouts de 500 ms) em application.properties via
 * variáveis de ambiente. A conexão é preguiçosa: a aplicação sobe sem Redis rodando.
 */
@Configuration
public class RedisCacheConfig {

    /** Chave em texto, valor em bytes (o JSON é gerado pelo RedisDashboardCache com o tipo concreto do DTO). */
    @Bean
    public RedisTemplate<String, byte[]> dashboardCacheRedisTemplate(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, byte[]> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);
        template.setKeySerializer(RedisSerializer.string());
        template.setValueSerializer(RedisSerializer.byteArray());
        template.setEnableDefaultSerializer(false);
        return template;
    }

    /**
     * Com a conexão caída, o Lettuce recusa o comando na hora em vez de enfileirá-lo até o timeout: o endpoint cai
     * no banco (BYPASS) sem esperar. A reconexão automática continua ligada.
     */
    @Bean
    public LettuceClientOptionsBuilderCustomizer dashboardCacheLettuceOptions() {
        return builder -> builder.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }
}
