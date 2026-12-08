package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import com.intera.adegaunderground.entity.TipoMovimentoVolume;
import jakarta.persistence.Entity;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * Compila, contra o mapeamento real e sem banco (dialeto MySQL), as consultas do resumo de perdas e a do
 * histórico de estoque com {@code custoTotal} (migration 023). Não executa nada.
 */
class LossSummaryQueryTest {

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

    @Test
    void summaryQueriesCompileWithAndWithoutPeriod() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 8, 0, 0);
        try (Session session = sessionFactory.openSession()) {
            for (LocalDateTime[] period : new LocalDateTime[][]{{start, end}, {null, null}}) {
                assertDoesNotThrow(() -> session.createSelectionQuery(MovimentoEstoqueRepository.RESUMO_POR_TIPO_JPQL,
                                Object[].class)
                        .setParameter("tipos", List.of(TipoMovimentoEstoque.PERDA, TipoMovimentoEstoque.AMOSTRA))
                        .setParameter("start", period[0])
                        .setParameter("end", period[1]));
                assertDoesNotThrow(() -> session.createSelectionQuery(MovimentoVolumeRepository.RESUMO_POR_TIPO_JPQL,
                                Object[].class)
                        .setParameter("tipos", List.of(TipoMovimentoVolume.PERDA, TipoMovimentoVolume.AMOSTRA))
                        .setParameter("start", period[0])
                        .setParameter("end", period[1]));
            }
        }
    }

    @Test
    void stockHistoryQueryWithCostCompiles() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session.createSelectionQuery(CursorQueryRepository.STOCK_MOVEMENTS_JPQL,
                            MovimentoEstoqueLinha.class)
                    .setParameter("before", 0)
                    .setParameter("idProduto", null)
                    .setParameter("tipo", TipoMovimentoEstoque.PERDA)
                    .setParameter("start", null)
                    .setParameter("end", null)
                    .setParameter("idFuncionario", null));
        }
    }
}
