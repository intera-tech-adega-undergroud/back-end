package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.StatusCaixa;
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
import org.springframework.data.jpa.repository.Query;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compila, contra o mapeamento real e sem banco (dialeto MySQL), a JPQL da listagem de caixas e as consultas
 * do DevolucaoRepository. Subir o Hibernate com todas as entidades também valida o mapeamento de Devolucao e
 * DevolucaoItem. Não executa nada: o resultado contra dados reais precisa de MySQL com as migrations 011 a 013.
 */
class RegisterAndReturnQueryTest {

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
    void registerListingQueryCompilesWithAndWithoutFilters() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session.createSelectionQuery(CursorQueryRepository.REGISTERS_JPQL, Caixa.class)
                    .setParameter("before", 9)
                    .setParameter("status", StatusCaixa.FECHADO)
                    .setParameter("start", LocalDateTime.of(2026, 12, 1, 0, 0))
                    .setParameter("end", LocalDateTime.of(2026, 12, 4, 0, 0))
                    .setParameter("idResponsavel", 4));
            assertDoesNotThrow(() -> session.createSelectionQuery(CursorQueryRepository.REGISTERS_JPQL, Caixa.class)
                    .setParameter("before", 0)
                    .setParameter("status", null)
                    .setParameter("start", null)
                    .setParameter("end", null)
                    .setParameter("idResponsavel", null));
        }
    }

    @Test
    void returnRepositoryQueriesCompile() {
        int checked = 0;
        try (Session session = sessionFactory.openSession()) {
            for (Method method : DevolucaoRepository.class.getDeclaredMethods()) {
                Query query = method.getAnnotation(Query.class);
                if (query == null || query.nativeQuery()) {
                    continue;
                }
                assertDoesNotThrow(() -> session.createQuery(query.value()), method.getName());
                checked++;
            }
        }
        assertTrue(checked >= 2, "esperava compilar as consultas do DevolucaoRepository");
    }
}
