package com.intera.adegaunderground.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static com.intera.adegaunderground.entity.PermissaoCodigo.*;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Autowired
    private JwtFilter jwtFilter;

        @Value("${app.security.swagger-public:false}")
        private boolean swaggerPublic;

        @Value("${app.security.cors.allowed-origins:http://localhost:5173}")
        private String allowedOrigins;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http
    ) throws Exception {

        http

                .cors(cors ->
                        cors.configurationSource(
                                corsConfigurationSource()
                        )
                )

                .csrf(csrf -> csrf.disable())

                .exceptionHandling(ex -> ex
                        // Sem login ou token inválido: 401 (o front volta para a tela de login).
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        // Logado, mas sem permissão: 403. Usa setStatus (e não sendError) para não passar
                        // pelo /error, onde a resposta virava 401 por não haver autenticação na nova passagem.
                        .accessDeniedHandler((request, response, negado) -> {
                            response.setStatus(HttpStatus.FORBIDDEN.value());
                            response.setContentType("application/json;charset=UTF-8");
                            response.getWriter().write("{\"message\":\"Acesso negado\"}");
                        }))

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(
                            HttpMethod.OPTIONS,
                            "/**"
                    ).permitAll();

                    // Só o login é público. POST /clientes passou a exigir vendas_registrar (regra abaixo).
                    auth.requestMatchers(
                            HttpMethod.POST,
                            "/funcionarios/login"
                    ).permitAll();

                    if (swaggerPublic) {
                        auth.requestMatchers(
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/v3/api-docs/**"
                        ).permitAll();
                    } else {
                        auth.requestMatchers(
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/v3/api-docs/**"
                        ).authenticated();
                    }

                    auth.requestMatchers(HttpMethod.GET, "/funcionarios/responsaveis").hasAuthority(VENDAS_REGISTRAR);
                    auth.requestMatchers(HttpMethod.GET, "/funcionarios", "/funcionarios/**").hasAuthority(USUARIOS_VER);
                    auth.requestMatchers(HttpMethod.POST, "/funcionarios").hasAuthority(USUARIOS_CRIAR);
                    auth.requestMatchers(HttpMethod.PUT, "/funcionarios/*").hasAuthority(USUARIOS_EDITAR);
                    auth.requestMatchers(HttpMethod.PATCH, "/funcionarios/*/desativar", "/funcionarios/*/reativar").hasAuthority(USUARIOS_DESATIVAR);
                    // Contrato do front (main): {ativo} delega para desativar/reativar, mesma autoridade.
                    auth.requestMatchers(HttpMethod.PATCH, "/funcionarios/*/status").hasAuthority(USUARIOS_DESATIVAR);
                    // Troca da própria senha: só autenticado. ANTES de /funcionarios/*/senha, que também casaria com "me".
                    auth.requestMatchers(HttpMethod.PATCH, "/funcionarios/me/senha").authenticated();
                    auth.requestMatchers(HttpMethod.PATCH, "/funcionarios/*/senha").hasAuthority(USUARIOS_RESET);

                    // Histórico de preços: produtos_preco (antes da regra geral de GET /produtos/**).
                    auth.requestMatchers(HttpMethod.GET, "/produtos/*/historico-preco").hasAuthority(PRODUTOS_PRECO);
                    auth.requestMatchers(HttpMethod.GET, "/produtos", "/produtos/**").hasAuthority(PRODUTOS_VER);
                    // Promoções (item 16): escrever = produtos_preco; ler (inclusive /vigentes do PDV) = produtos_ver.
                    auth.requestMatchers(HttpMethod.GET, "/promocoes", "/promocoes/**").hasAuthority(PRODUTOS_VER);
                    auth.requestMatchers(HttpMethod.POST, "/promocoes").hasAuthority(PRODUTOS_PRECO);
                    auth.requestMatchers(HttpMethod.PUT, "/promocoes/*").hasAuthority(PRODUTOS_PRECO);
                    auth.requestMatchers(HttpMethod.PATCH, "/promocoes/*/ativo").hasAuthority(PRODUTOS_PRECO);
                    auth.requestMatchers(HttpMethod.POST, "/produtos").hasAuthority(PRODUTOS_CRIAR);
                    auth.requestMatchers(HttpMethod.PUT, "/produtos/**").hasAuthority(PRODUTOS_CRIAR);
                    auth.requestMatchers(HttpMethod.DELETE, "/produtos/**").hasAuthority(PRODUTOS_EXCLUIR);
                    auth.requestMatchers(HttpMethod.PATCH, "/produtos/*/entrada").hasAuthority(ESTOQUE_ENTRADA);
                    // D-R: perda/amostra (estoque_perdas) ou ajuste (estoque_ajuste); o tipo do corpo é conferido no EstoqueService.
                    auth.requestMatchers(HttpMethod.POST, "/produtos/*/movimentos").hasAnyAuthority(ESTOQUE_PERDAS, ESTOQUE_AJUSTE);
                    // Etapa 5: perda/amostra de drink pronto (baixa os ingredientes); o serviço confere a permissão de novo.
                    auth.requestMatchers(HttpMethod.POST, "/drinks/*/baixas").hasAuthority(ESTOQUE_PERDAS);
                    // D-S: livro de movimentações de estoque.
                    auth.requestMatchers(HttpMethod.GET, "/estoque/movimentos").hasAuthority(ESTOQUE_HISTORICO);
                    // Valor das perdas e amostras (migration 023): mesma permissão do histórico.
                    auth.requestMatchers(HttpMethod.GET, "/estoque/perdas/resumo").hasAuthority(ESTOQUE_HISTORICO);
                    // D-P: composição do combo. As leituras de /combos continuam só autenticadas (como o GET /combos já era).
                    auth.requestMatchers(HttpMethod.PUT, "/combos/*/componentes").hasAuthority(PRODUTOS_CRIAR);
                    auth.requestMatchers(HttpMethod.POST, "/notas-fiscais/**").hasAuthority(ESTOQUE_ENTRADA);

                    auth.requestMatchers(HttpMethod.GET, "/unidadesBebidas", "/unidadesBebidas/**").hasAuthority(ESTOQUE_VER);
                    auth.requestMatchers(HttpMethod.POST, "/unidadesBebidas").hasAuthority(ESTOQUE_AJUSTE);
                    // Saída de ml por amostra ou perda (D-H). O GET /unidadesBebidas/{id}/movimentos cai em estoque_ver.
                    auth.requestMatchers(HttpMethod.POST, "/unidadesBebidas/*/saidas").hasAuthority(ESTOQUE_PERDAS);
                    auth.requestMatchers(HttpMethod.PUT, "/unidadesBebidas/**").hasAuthority(ESTOQUE_AJUSTE);
                    auth.requestMatchers(HttpMethod.DELETE, "/unidadesBebidas/**").hasAuthority(ESTOQUE_PERDAS);

                    auth.requestMatchers(HttpMethod.GET, "/caixas/abertos").hasAnyAuthority(VENDAS_REGISTRAR, CAIXA_ABRIR_FECHAR, CAIXA_MOVIMENTAR);
                    auth.requestMatchers(HttpMethod.POST, "/caixas").hasAuthority(CAIXA_ABRIR_FECHAR);
                    auth.requestMatchers(HttpMethod.PATCH, "/caixas/*/fechar").hasAuthority(CAIXA_ABRIR_FECHAR);
                    // Relatório e listagem: quem tem caixa_abrir_fechar vê qualquer caixa; os demais, só o próprio (regra no CaixaService).
                    auth.requestMatchers(HttpMethod.GET, "/caixas/paginados", "/caixas/{id:\\d+}")
                            .hasAnyAuthority(VENDAS_REGISTRAR, CAIXA_ABRIR_FECHAR, CAIXA_MOVIMENTAR);
                    auth.requestMatchers(HttpMethod.POST, "/caixas/*/sangrias", "/caixas/*/entradas").hasAuthority(CAIXA_MOVIMENTAR);

                    auth.requestMatchers(HttpMethod.POST, "/eventos/venda").hasAuthority(VENDAS_REGISTRAR);
                    auth.requestMatchers(HttpMethod.GET, "/eventos/vendas/paginados").hasAuthority(VENDAS_HISTORICO);
                    // Dashboard: o escopo CAIXA ainda aplica a regra de posse do caixa no DashboardService.
                    auth.requestMatchers(HttpMethod.GET, "/eventos/dashboard/resumo", "/eventos/dashboard/mais-vendidos",
                            "/eventos/dashboard/ranking-vendedores")
                            .hasAuthority(VENDAS_HISTORICO);
                    auth.requestMatchers(HttpMethod.GET, "/eventos/dashboard/reposicao").hasAnyAuthority(VENDAS_HISTORICO, ESTOQUE_VER);
                    auth.requestMatchers(HttpMethod.GET, "/eventos/{id:\\d+}").hasAuthority(VENDAS_HISTORICO);
                    auth.requestMatchers(HttpMethod.POST, "/eventos/{id:\\d+}/cancelamento",
                            "/eventos/{id:\\d+}/devolucoes").hasAuthority(VENDAS_CANCELAR);
                    auth.requestMatchers(HttpMethod.GET, "/eventos", "/eventos/vendas-mes", "/eventos/faturamento-dia",
                            "/eventos/ranking-funcionarios", "/eventos/grafico-dashboard", "/itens-eventos").hasAuthority(VENDAS_HISTORICO);
                    // D-W: estorno de recebimento de fiado, para qualquer usuário com vendas_cancelar (antes da regra de /fiados/**).
                    auth.requestMatchers(HttpMethod.POST, "/fiados/recebimentos/*/cancelamento").hasAuthority(VENDAS_CANCELAR);
                    auth.requestMatchers("/eventos/fiados", "/fiados/**").hasAuthority(VENDAS_REGISTRAR);
                    // D-U: extrato de fiado do cliente, mesma permissão de /fiados/** (antes da regra geral de /clientes/**).
                    auth.requestMatchers(HttpMethod.GET, "/clientes/*/fiado").hasAuthority(VENDAS_REGISTRAR);
                    // Cadastro de clientes: mesma permissão de /fiados/**; excluir pede vendas_cancelar.
                    auth.requestMatchers(HttpMethod.POST, "/clientes").hasAuthority(VENDAS_REGISTRAR);
                    auth.requestMatchers(HttpMethod.GET, "/clientes", "/clientes/**").hasAuthority(VENDAS_REGISTRAR);
                    auth.requestMatchers(HttpMethod.PUT, "/clientes/*").hasAuthority(VENDAS_REGISTRAR);
                    auth.requestMatchers(HttpMethod.DELETE, "/clientes/*").hasAuthority(VENDAS_CANCELAR);

                    auth.requestMatchers(
                            "/clientes/**",
                            "/funcionarios/**",
                            "/notas-fiscais/**"
                    ).authenticated();

                    auth.anyRequest().authenticated();
                })

                .addFilterBefore(
                        jwtFilter,
                        UsernamePasswordAuthenticationFilter.class
                );

        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {

        CorsConfiguration configuration =
                new CorsConfiguration();

        List<String> parsedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isBlank())
                .collect(Collectors.toList());

        configuration.setAllowedOrigins(parsedOrigins);

        configuration.setAllowedMethods(
                Arrays.asList(
                        "GET",
                        "POST",
                        "PUT",
                        "PATCH",
                        "DELETE",
                        "OPTIONS"
                )
        );

        configuration.setAllowedHeaders(
                Arrays.asList(
                        "Authorization",
                        "Content-Type"
                )
        );

        configuration.setExposedHeaders(
                // X-Cache: HIT/MISS/BYPASS do cache Redis do dashboard, legível pelo front.
                Arrays.asList("Authorization", "X-Cache")
        );

        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration(
                "/**",
                configuration
        );

        return source;
    }
}
