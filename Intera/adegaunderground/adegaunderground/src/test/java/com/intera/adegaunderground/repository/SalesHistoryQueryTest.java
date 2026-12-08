package com.intera.adegaunderground.repository;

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

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Compila a JPQL do histórico de vendas contra o mapeamento real das entidades, com o dialeto MySQL e
 * SEM banco (o Hibernate sobe sem conexão). Pega erro de nome de atributo, de tipo de parâmetro e de
 * construtor da projeção, que de outro modo só apareceria em produção. Não executa a consulta: o
 * resultado dos filtros contra dados reais precisa de MySQL.
 */
class SalesHistoryQueryTest {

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
    void salesHistoryQueryCompilesWithAllFiltersBound() {
        try (Session session = sessionFactory.openSession()) {
            SelectionQuery<VendaHistoricoLinha> query = assertDoesNotThrow(() ->
                    session.createSelectionQuery(CursorQueryRepository.SALES_HISTORY_JPQL, VendaHistoricoLinha.class));
            assertDoesNotThrow(() -> query
                    .setParameter("before", 30)
                    .setParameter("idVenda", 42)
                    .setParameter("start", LocalDateTime.of(2026, 12, 1, 0, 0))
                    .setParameter("end", LocalDateTime.of(2026, 12, 4, 0, 0))
                    .setParameter("idResponsavel", 4)
                    .setParameter("idCaixa", 5));
            assertNotNull(query);
        }
    }

    // D-J: descontos dos caixas em lote (projeção DescontosCaixa: Integer, BigDecimal, Long).
    @Test
    void registerDiscountsQueryCompiles() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session
                    .createSelectionQuery(CaixaRepository.DESCONTOS_JPQL, DescontosCaixa.class)
                    .setParameter("ids", java.util.List.of(5, 6)));
        }
    }

    // D-K: histórico de preços (entidade HistoricoPrecoProduto mapeada na historico_preco_produto da 007).
    @Test
    void priceHistoryQueryCompiles() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session
                    .createSelectionQuery(HistoricoPrecoRepository.HISTORICO_JPQL,
                            com.intera.adegaunderground.dto.HistoricoPrecoDTO.class)
                    .setParameter("idProduto", 7)
                    .setParameter("start", LocalDateTime.of(2026, 9, 7, 0, 0))
                    .setParameter("end", LocalDateTime.of(2026, 12, 6, 0, 0)));
        }
    }

    @Test
    void salesHistoryQueryAcceptsNullFilters() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session
                    .createSelectionQuery(CursorQueryRepository.SALES_HISTORY_JPQL, VendaHistoricoLinha.class)
                    .setParameter("before", 0)
                    .setParameter("idVenda", null)
                    .setParameter("start", null)
                    .setParameter("end", null)
                    .setParameter("idResponsavel", null)
                    .setParameter("idCaixa", null));
        }
    }

    // GET /eventos/paginados (contrato da main): mesma consulta, com e sem período.
    @Test
    void salesAfterQueryFromMainCompiles() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session
                    .createSelectionQuery(CursorQueryRepository.SALES_AFTER_JPQL, Object[].class)
                    .setParameter("tipo", com.intera.adegaunderground.entity.TipoEvento.VENDA)
                    .setParameter("after", 0)
                    .setParameter("start", LocalDateTime.of(2026, 12, 1, 0, 0))
                    .setParameter("end", LocalDateTime.of(2026, 12, 4, 0, 0)));
            assertDoesNotThrow(() -> session
                    .createSelectionQuery(CursorQueryRepository.SALES_AFTER_JPQL, Object[].class)
                    .setParameter("tipo", com.intera.adegaunderground.entity.TipoEvento.VENDA)
                    .setParameter("after", 10)
                    .setParameter("start", null)
                    .setParameter("end", null));
        }
    }

    // D-N: filtros de inativos das listagens de produto compilados contra o mapeamento.
    @Test
    void productListingQueriesCompileWithTheInactiveFilter() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session.createSelectionQuery(CursorQueryRepository.STOCK_JPQL,
                            com.intera.adegaunderground.entity.Produto.class)
                    .setParameter("after", 0).setParameter("search", "hei").setParameter("incluirInativos", false));
            assertDoesNotThrow(() -> session.createSelectionQuery(ProdutoRepository.LISTAGEM_JPQL,
                            com.intera.adegaunderground.entity.Produto.class)
                    .setParameter("incluirInativos", true));
            assertDoesNotThrow(() -> session.createSelectionQuery(ProdutoRepository.BUSCA_NOME_JPQL,
                            com.intera.adegaunderground.entity.Produto.class)
                    .setParameter("nome", "Heineken").setParameter("incluirInativos", false));
        }
    }

    // D-S: livro de estoque com todos os filtros; D-P: composição e listagem de combos e o DELETE da composição.
    @Test
    void stockMovementAndComboQueriesCompile() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session.createSelectionQuery(CursorQueryRepository.STOCK_MOVEMENTS_JPQL,
                            MovimentoEstoqueLinha.class)
                    .setParameter("before", 0).setParameter("idProduto", 7)
                    .setParameter("tipo", com.intera.adegaunderground.entity.TipoMovimentoEstoque.PERDA)
                    .setParameter("start", java.time.LocalDateTime.of(2026, 12, 1, 0, 0))
                    .setParameter("end", java.time.LocalDateTime.of(2026, 12, 6, 0, 0))
                    .setParameter("idFuncionario", 4));
            assertDoesNotThrow(() -> session.createSelectionQuery(ComboRepository.COMPONENTES_JPQL,
                            com.intera.adegaunderground.entity.Combo.class)
                    .setParameter("idCombo", 30));
            assertDoesNotThrow(() -> session.createSelectionQuery(ComboRepository.LISTAGEM_JPQL,
                    com.intera.adegaunderground.entity.Combo.class));
            assertDoesNotThrow(() -> session.createMutationQuery(ComboRepository.APAGAR_COMPONENTES_JPQL)
                    .setParameter("idCombo", 30));
        }
    }

    // D-U: extrato de fiado; 016: total por forma do caixa só com vendas.
    @Test
    void fiadoStatementAndRegisterPaymentQueriesCompile() {
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session.createSelectionQuery(ExtratoFiadoQueryRepository.EVENTOS_JPQL,
                            ExtratoEventoLinha.class)
                    .setParameter("idCliente", 1).setParameter("start", java.time.LocalDateTime.of(2026, 12, 1, 0, 0)));
            assertDoesNotThrow(() -> session.createSelectionQuery(ExtratoFiadoQueryRepository.DEVOLUCOES_JPQL,
                            ExtratoDevolucaoLinha.class)
                    .setParameter("idCliente", 1).setParameter("start", null));
            assertDoesNotThrow(() -> session.createSelectionQuery(EventoPagamentoRepository.TOTAIS_POR_FORMA_JPQL,
                            com.intera.adegaunderground.dto.TotalFormaPagamentoDTO.class)
                    .setParameter("idCaixa", 5));
        }
    }

    // D-T/D-W: as consultas de venda continuam filtrando tipo VENDA (recebimento de fiado fica de fora).
    @Test
    void saleQueriesKeepFilteringOnlySales() {
        String venda = "TipoEvento.VENDA";
        for (String jpql : java.util.List.of(CursorQueryRepository.SALES_HISTORY_JPQL,
                DashboardQueryRepository.SALES_JPQL, DashboardQueryRepository.ITEMS_JPQL,
                DashboardQueryRepository.WITHOUT_SPLIT_JPQL, DashboardQueryRepository.PAYMENTS_JPQL,
                DashboardQueryRepository.CANCELLED_JPQL, DashboardQueryRepository.SALES_BY_DAY_JPQL,
                DashboardQueryRepository.SALES_BY_HOUR_JPQL, DashboardQueryRepository.TOP_PRODUCTS_JPQL,
                CaixaRepository.DESCONTOS_JPQL, EventoPagamentoRepository.TOTAIS_POR_FORMA_JPQL)) {
            org.junit.jupiter.api.Assertions.assertTrue(jpql.contains(venda), jpql);
            org.junit.jupiter.api.Assertions.assertFalse(jpql.contains("RECEBIMENTO"), jpql);
        }
    }

    // D-Q e item 15: consultas de promoção, produtos-alvo e itens da venda com a promoção.
    @Test
    void promotionQueriesCompile() {
        java.time.LocalDateTime now = java.time.LocalDateTime.of(2026, 12, 5, 12, 0);
        try (Session session = sessionFactory.openSession()) {
            assertDoesNotThrow(() -> session.createSelectionQuery(PromocaoRepository.VIGENTES_PARA_JPQL,
                            com.intera.adegaunderground.entity.Promocao.class)
                    .setParameter("produtos", java.util.List.of(1)).setParameter("categorias", java.util.List.of(2))
                    .setParameter("agora", now));
            assertDoesNotThrow(() -> session.createSelectionQuery(PromocaoRepository.VIGENTES_JPQL,
                            com.intera.adegaunderground.entity.Promocao.class).setParameter("agora", now));
            for (Integer id : new Integer[]{1, null}) {
                assertDoesNotThrow(() -> session.createSelectionQuery(PromocaoRepository.LISTAGEM_JPQL,
                                com.intera.adegaunderground.entity.Promocao.class)
                        .setParameter("vigentes", true).setParameter("agora", now)
                        .setParameter("idProduto", id).setParameter("idCategoria", id));
            }
            assertDoesNotThrow(() -> session.createSelectionQuery(ProdutoRepository.ALVOS_DE_PROMOCAO_JPQL,
                            com.intera.adegaunderground.entity.Produto.class)
                    .setParameter("ids", java.util.List.of(1)).setParameter("categorias", java.util.List.of(2)));
            assertDoesNotThrow(() -> session.createSelectionQuery("select i from ItemEvento i join fetch i.produto"
                            + " left join fetch i.promocao where i.evento.idEvento = :idEvento",
                    com.intera.adegaunderground.entity.ItemEvento.class).setParameter("idEvento", 1));
            assertDoesNotThrow(() -> session.createSelectionQuery(
                            "select c from EventoComboItem c where c.idEvento = :id",
                            com.intera.adegaunderground.entity.EventoComboItem.class).setParameter("id", 1));
        }
    }
}
