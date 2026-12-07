package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Produto;
import jakarta.persistence.Entity;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.query.SelectionQuery;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Compila as JPQL do dashboard contra o mapeamento real, sem banco (dialeto MySQL), com os tipos de resultado
 * usados pelo DashboardQueryRepository e com o filtro de caixa preenchido e nulo. Não executa: os números
 * contra dados reais precisam de MySQL com as migrations 011 e 012.
 */
class DashboardQueryTest {

    private static StandardServiceRegistry registry;
    private static SessionFactory sessionFactory;

    @BeforeAll
    static void bootHibernateWithoutDatabase() throws Exception {
        registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", "false")
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .build();
        MetadataSources sources = new MetadataSources(registry);
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        for (BeanDefinition entity : scanner.findCandidateComponents("com.intera.adegaunderground.entity")) {
            sources.addAnnotatedClass(ClassUtils.forName(entity.getBeanClassName(), null));
        }
        sessionFactory = sources.buildMetadata().buildSessionFactory();
    }

    @AfterAll
    static void close() {
        if (sessionFactory != null) sessionFactory.close();
        if (registry != null) StandardServiceRegistryBuilder.destroy(registry);
    }

    private static <T> void compiles(String jpql, Class<T> type) {
        for (Integer idCaixa : new Integer[]{5, null}) {
            try (Session session = sessionFactory.openSession()) {
                assertDoesNotThrow(() -> {
                    SelectionQuery<T> q = session.createSelectionQuery(jpql, type);
                    q.setParameter("start", LocalDateTime.of(2026, 12, 1, 0, 0));
                    q.setParameter("end", LocalDateTime.of(2026, 12, 2, 0, 0));
                    q.setParameter("idCaixa", idCaixa);
                }, jpql);
            }
        }
    }

    @Test
    void salesSummaryQueriesCompileWithTheirResultTypes() {
        compiles(DashboardQueryRepository.SALES_JPQL, Object[].class);
        compiles(DashboardQueryRepository.ITEMS_JPQL, Long.class);
        compiles(DashboardQueryRepository.WITHOUT_SPLIT_JPQL, BigDecimal.class);
        compiles(DashboardQueryRepository.PAYMENTS_JPQL, TotalFormaPagamentoDTO.class);
        compiles(DashboardQueryRepository.RETURNS_JPQL, BigDecimal.class);
        compiles(DashboardQueryRepository.CANCELLED_JPQL, Long.class);
        compiles(DashboardQueryRepository.SALES_COST_JPQL, Object[].class);
        compiles(DashboardQueryRepository.RETURNS_COST_JPQL, Object[].class);
    }

    /**
     * RETURNS_COST_JPQL junta DevolucaoItem com ItemEvento por (idEvento, idProduto). Isso só não duplica valores
     * porque essa é a chave de ItemEvento (PK (id_evento, id_produto) no banco; o registro de venda soma linhas
     * repetidas do mesmo produto). Se a chave mudar, a junção precisa passar a usar o item exato.
     */
    @Test
    void returnsCostJoinReliesOnItemEventoKeyBeingSaleAndProduct() {
        jakarta.persistence.metamodel.EntityType<com.intera.adegaunderground.entity.ItemEvento> item =
                sessionFactory.getMetamodel().entity(com.intera.adegaunderground.entity.ItemEvento.class);

        org.junit.jupiter.api.Assertions.assertEquals(Set.of("evento", "produto"),
                item.getIdClassAttributes().stream()
                        .map(jakarta.persistence.metamodel.Attribute::getName)
                        .collect(java.util.stream.Collectors.toSet()),
                "A chave de ItemEvento mudou: revise a junção de DashboardQueryRepository.RETURNS_COST_JPQL");
    }

    @Test
    void seriesQueriesCompileAndBucketByHourOrDay() {
        for (String jpql : new String[]{DashboardQueryRepository.SALES_BY_HOUR_JPQL, DashboardQueryRepository.SALES_BY_DAY_JPQL,
                DashboardQueryRepository.RETURNS_BY_HOUR_JPQL, DashboardQueryRepository.RETURNS_BY_DAY_JPQL}) {
            compiles(jpql, Object[].class);
        }
        // O balde por hora é um inteiro e o por dia uma data (o serviço converte os dois). O Hibernate confere o
        // tipo pedido contra o da seleção ao criar a consulta.
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session.createSelectionQuery(
                    "SELECT extract(hour from e.dataHoraEvento) FROM Evento e", Integer.class));
            assertDoesNotThrow(() -> session.createSelectionQuery(
                    "SELECT extract(date from d.criadoEm) FROM Devolucao d", java.time.LocalDate.class));
            assertThrows(Exception.class, () -> session.createSelectionQuery(
                    "SELECT extract(date from d.criadoEm) FROM Devolucao d", Integer.class));
        }
    }

    @Test
    void restockQueryCompilesWithTheAlertCategories() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session.createSelectionQuery(DashboardQueryRepository.RESTOCK_JPQL, Produto.class)
                    .setParameter("categorias", Set.of(CategoriaBebida.BEBIDA_UNIDADE, CategoriaBebida.DIVERSOS)));
        }
    }

    @Test
    void topProductsQueryCompilesForStoreAndRegister() {
        compiles(DashboardQueryRepository.TOP_PRODUCTS_JPQL, Object[].class);
        compiles(DashboardQueryRepository.TOP_PRODUCTS_RETURNS_JPQL, Object[].class);
    }

    @Test
    void sellerRankingQueriesCompile() {
        compiles(DashboardQueryRepository.SELLER_SALES_JPQL, Object[].class);
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session.createSelectionQuery(DashboardQueryRepository.SELLER_RETURNS_JPQL,
                            Object[].class)
                    .setParameter("start", LocalDateTime.of(2026, 12, 1, 0, 0))
                    .setParameter("end", LocalDateTime.of(2026, 12, 2, 0, 0)));
        }
    }
}
