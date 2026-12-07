package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Produto;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * Consultas do dashboard. Período sempre [start, end) e escopo opcional por caixa ({@code idCaixa} nulo = loja).
 * Vendas: só tipo VENDA e status CONCLUIDA, pelos valores gravados na venda. As JPQL são públicas para o teste
 * que as compila contra o mapeamento.
 */
@Repository
public class DashboardQueryRepository {

    private static final String VENDAS_NO_PERIODO = """
            e.tipo = com.intera.adegaunderground.entity.TipoEvento.VENDA
              AND e.dataHoraEvento >= :start AND e.dataHoraEvento < :end
              AND (:idCaixa IS NULL OR e.idCaixa = :idCaixa)
            """;

    private static final String VENDAS_VALIDAS = VENDAS_NO_PERIODO
            + " AND e.status = com.intera.adegaunderground.entity.StatusVenda.CONCLUIDA ";

    /** Vendas canceladas, pela data DA VENDA (o mesmo período e escopo do faturamento). */
    public static final String CANCELLED_JPQL = "SELECT COUNT(e) FROM Evento e WHERE " + VENDAS_NO_PERIODO
            + " AND e.status = com.intera.adegaunderground.entity.StatusVenda.CANCELADA";

    // Série: balde por hora (período de um dia) ou por dia. [balde, quantidade, valor].
    private static final String HORA_VENDA = "extract(hour from e.dataHoraEvento)";
    private static final String DIA_VENDA = "extract(date from e.dataHoraEvento)";
    private static final String HORA_DEVOLUCAO = "extract(hour from d.criadoEm)";
    private static final String DIA_DEVOLUCAO = "extract(date from d.criadoEm)";

    public static final String SALES_BY_HOUR_JPQL = salesSeries(HORA_VENDA);
    public static final String SALES_BY_DAY_JPQL = salesSeries(DIA_VENDA);
    public static final String RETURNS_BY_HOUR_JPQL = returnsSeries(HORA_DEVOLUCAO);
    public static final String RETURNS_BY_DAY_JPQL = returnsSeries(DIA_DEVOLUCAO);

    private static String salesSeries(String bucket) {
        return "SELECT " + bucket + ", COUNT(e), COALESCE(SUM(e.total), 0) FROM Evento e WHERE " + VENDAS_VALIDAS
                + " GROUP BY " + bucket + " ORDER BY " + bucket;
    }

    private static String returnsSeries(String bucket) {
        return "SELECT " + bucket + ", COUNT(d), COALESCE(SUM(d.valorTotal), 0) FROM Devolucao d"
                + " WHERE d.criadoEm >= :start AND d.criadoEm < :end"
                + " AND (:idCaixa IS NULL OR d.caixa.idCaixa = :idCaixa)"
                + " GROUP BY " + bucket + " ORDER BY " + bucket;
    }

    public static final String SALES_JPQL = "SELECT COUNT(e), COALESCE(SUM(e.total), 0) FROM Evento e WHERE "
            + VENDAS_VALIDAS;

    public static final String ITEMS_JPQL = "SELECT COALESCE(SUM(i.quantidade), 0) FROM ItemEvento i JOIN i.evento e"
            + " WHERE " + VENDAS_VALIDAS;

    public static final String WITHOUT_SPLIT_JPQL = "SELECT COALESCE(SUM(e.total), 0) FROM Evento e WHERE "
            + VENDAS_VALIDAS + " AND NOT EXISTS (SELECT 1 FROM EventoPagamento p WHERE p.evento = e)";

    public static final String PAYMENTS_JPQL = "SELECT new com.intera.adegaunderground.dto.TotalFormaPagamentoDTO("
            + " f.codigo, f.descricao, f.ehDinheiro, f.geraSaldoDevedor, COUNT(p), SUM(p.valorAplicado), SUM(p.troco))"
            + " FROM EventoPagamento p JOIN p.formaPagamento f JOIN p.evento e WHERE " + VENDAS_VALIDAS
            + " GROUP BY f.idFormaPagamento, f.codigo, f.descricao, f.ehDinheiro, f.geraSaldoDevedor"
            + " ORDER BY f.idFormaPagamento";

    // Devoluções parciais pela data DA DEVOLUÇÃO; no escopo de caixa, pelo caixa em que a devolução foi feita.
    public static final String RETURNS_JPQL = """
            SELECT COALESCE(SUM(d.valorTotal), 0)
            FROM Devolucao d
            WHERE d.criadoEm >= :start AND d.criadoEm < :end
              AND (:idCaixa IS NULL OR d.caixa.idCaixa = :idCaixa)
            """;

    /**
     * Mais vendidos (BRUTO): itens das vendas CONCLUIDAS do período/escopo, agrupados pelo produto vendido (o combo
     * é o próprio item; componentes não são expandidos). [idProduto, nome, categoria (enum ou null), quantidade,
     * valor]. Valor = subtotal gravado no item; em item antigo sem subtotal, preço gravado × quantidade.
     * Ordem: quantidade, valor (decrescentes), nome, id. O DashboardService desconta TOP_PRODUCTS_RETURNS_JPQL.
     */
    public static final String TOP_PRODUCTS_JPQL = "SELECT p.idProduto, p.nome, c.categoria,"
            + " SUM(i.quantidade) AS qtd,"
            + " COALESCE(SUM(COALESCE(i.subtotalItem, i.precoUnitario * i.quantidade)), 0) AS valor"
            + " FROM ItemEvento i JOIN i.evento e JOIN i.produto p LEFT JOIN p.categoria c"
            + " WHERE " + VENDAS_VALIDAS
            + " GROUP BY p.idProduto, p.nome, c.categoria"
            + " ORDER BY qtd DESC, valor DESC, LOWER(p.nome) ASC, p.idProduto ASC";

    /**
     * Itens devolvidos por produto (devolução parcial), na convenção do resumo: pela data e pelo caixa DA
     * DEVOLUÇÃO. [idProduto, quantidade devolvida, valor devolvido (devolucao_item.valor)].
     */
    public static final String TOP_PRODUCTS_RETURNS_JPQL = "SELECT di.idProduto, COALESCE(SUM(di.quantidade), 0),"
            + " COALESCE(SUM(di.valor), 0)"
            + " FROM DevolucaoItem di JOIN di.devolucao d"
            + " WHERE d.criadoEm >= :start AND d.criadoEm < :end"
            + " AND (:idCaixa IS NULL OR d.caixa.idCaixa = :idCaixa)"
            + " GROUP BY di.idProduto";

    /**
     * Ranking por vendedor (só loja): vendas CONCLUIDAS do período agrupadas pelo funcionário da venda.
     * [idFuncionario, nomeUsuario, ativo, quantidade de vendas, faturamento bruto]. Usa idx_evento_tipo_status_data.
     */
    public static final String SELLER_SALES_JPQL = "SELECT f.idFuncionario, f.nomeUsuario, f.ativo, COUNT(e),"
            + " COALESCE(SUM(e.total), 0) FROM Evento e JOIN e.funcionario f WHERE " + VENDAS_VALIDAS
            + " GROUP BY f.idFuncionario, f.nomeUsuario, f.ativo";

    /**
     * Devoluções parciais do período (pela data DA DEVOLUÇÃO, como no resumo), atribuídas ao funcionário que fez a
     * venda devolvida. [idFuncionario, nomeUsuario, ativo, valor]. Usa idx_devolucao_criado e a PK do evento.
     */
    public static final String SELLER_RETURNS_JPQL = "SELECT f.idFuncionario, f.nomeUsuario, f.ativo,"
            + " COALESCE(SUM(d.valorTotal), 0)"
            + " FROM Devolucao d JOIN Evento e ON e.idEvento = d.idEvento JOIN e.funcionario f"
            + " WHERE d.criadoEm >= :start AND d.criadoEm < :end"
            + " GROUP BY f.idFuncionario, f.nomeUsuario, f.ativo";

    /**
     * Receita do item com o desconto da venda rateado pelo subtotal (venda sem subtotal: fator 1). Item antigo sem
     * subtotal gravado: preço gravado × quantidade.
     */
    private static final String RECEITA_ITEM = "COALESCE(i.subtotalItem, i.precoUnitario * i.quantidade)"
            + " * (CASE WHEN e.subtotal IS NOT NULL AND e.subtotal > 0 THEN e.total / e.subtotal ELSE 1 END)";

    /**
     * Custo dos itens vendidos (lucro bruto): [receita, receita dos itens com custo, Σ custo × quantidade dos itens
     * com custo, itens sem custo, linhas]. Mesmo período/escopo do faturamento (data e caixa da venda).
     */
    public static final String SALES_COST_JPQL = "SELECT COALESCE(SUM(" + RECEITA_ITEM + "), 0),"
            + " COALESCE(SUM(CASE WHEN i.custoUnitario IS NOT NULL THEN " + RECEITA_ITEM + " ELSE 0 END), 0),"
            + " COALESCE(SUM(CASE WHEN i.custoUnitario IS NOT NULL THEN i.custoUnitario * i.quantidade ELSE 0 END), 0),"
            + " COALESCE(SUM(CASE WHEN i.custoUnitario IS NULL THEN 1 ELSE 0 END), 0),"
            + " COUNT(i)"
            + " FROM ItemEvento i JOIN i.evento e WHERE " + VENDAS_VALIDAS;

    /**
     * Itens devolvidos no período (data e caixa DA DEVOLUÇÃO, como o faturamento), com o custo do item ORIGINAL da
     * venda (snapshot): [valor devolvido, valor dos itens com custo, Σ custo × quantidade devolvida, itens sem custo,
     * linhas, quantidade devolvida].
     */
    public static final String RETURNS_COST_JPQL = "SELECT COALESCE(SUM(di.valor), 0),"
            + " COALESCE(SUM(CASE WHEN i.custoUnitario IS NOT NULL THEN di.valor ELSE 0 END), 0),"
            + " COALESCE(SUM(CASE WHEN i.custoUnitario IS NOT NULL THEN i.custoUnitario * di.quantidade ELSE 0 END), 0),"
            + " COALESCE(SUM(CASE WHEN i.custoUnitario IS NULL THEN 1 ELSE 0 END), 0),"
            + " COUNT(di), COALESCE(SUM(di.quantidade), 0)"
            + " FROM DevolucaoItem di JOIN di.devolucao d"
            + " JOIN ItemEvento i ON i.evento.idEvento = d.idEvento AND i.produto.idProduto = di.idProduto"
            + " WHERE d.criadoEm >= :start AND d.criadoEm < :end"
            + " AND (:idCaixa IS NULL OR d.caixa.idCaixa = :idCaixa)";

    public static final String RESTOCK_JPQL = """
            SELECT p
            FROM Produto p
            JOIN FETCH p.categoria c
            WHERE c.categoria IN :categorias
              AND p.qtdUnidade IS NOT NULL AND p.qtdMinimo IS NOT NULL
              AND p.qtdUnidade <= p.qtdMinimo
              AND (p.ativo IS NULL OR p.ativo = true)
            """;

    private final EntityManager entityManager;

    public DashboardQueryRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** [quantidade de vendas, faturamento bruto]. */
    public Object[] vendas(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return entityManager.createQuery(SALES_JPQL, Object[].class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getSingleResult();
    }

    public long itens(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return ((Number) periodo(entityManager.createQuery(ITEMS_JPQL), start, end, idCaixa).getSingleResult())
                .longValue();
    }

    public BigDecimal semDivisaoRegistrada(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return entityManager.createQuery(WITHOUT_SPLIT_JPQL, BigDecimal.class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getSingleResult();
    }

    public List<TotalFormaPagamentoDTO> formasPagamento(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return entityManager.createQuery(PAYMENTS_JPQL, TotalFormaPagamentoDTO.class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getResultList();
    }

    public BigDecimal devolucoes(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return entityManager.createQuery(RETURNS_JPQL, BigDecimal.class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getSingleResult();
    }

    public long canceladas(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return entityManager.createQuery(CANCELLED_JPQL, Long.class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getSingleResult();
    }

    /** Vendas válidas por balde: [hora (Integer) ou dia (LocalDate), quantidade, valor]. */
    public List<Object[]> serieVendas(LocalDateTime start, LocalDateTime end, Integer idCaixa, boolean porHora) {
        return entityManager.createQuery(porHora ? SALES_BY_HOUR_JPQL : SALES_BY_DAY_JPQL, Object[].class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getResultList();
    }

    /** Devoluções parciais por balde, pela data da devolução: [hora ou dia, quantidade, valor]. */
    public List<Object[]> serieDevolucoes(LocalDateTime start, LocalDateTime end, Integer idCaixa, boolean porHora) {
        return entityManager.createQuery(porHora ? RETURNS_BY_HOUR_JPQL : RETURNS_BY_DAY_JPQL, Object[].class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getResultList();
    }

    /**
     * Todas as linhas de TOP_PRODUCTS_JPQL (bruto, sem limite): o limite é aplicado no DashboardService depois de
     * descontar as devoluções, porque a ordem líquida pode diferir da bruta.
     */
    public List<Object[]> maisVendidos(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return entityManager.createQuery(TOP_PRODUCTS_JPQL, Object[].class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getResultList();
    }

    /** Linhas de TOP_PRODUCTS_RETURNS_JPQL. */
    public List<Object[]> devolvidosPorProduto(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return entityManager.createQuery(TOP_PRODUCTS_RETURNS_JPQL, Object[].class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getResultList();
    }

    /** Linhas de SELLER_SALES_JPQL (loja inteira). */
    public List<Object[]> vendasPorVendedor(LocalDateTime start, LocalDateTime end) {
        return entityManager.createQuery(SELLER_SALES_JPQL, Object[].class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", null)
                .getResultList();
    }

    /** Linhas de SELLER_RETURNS_JPQL (loja inteira). */
    public List<Object[]> devolucoesPorVendedor(LocalDateTime start, LocalDateTime end) {
        return entityManager.createQuery(SELLER_RETURNS_JPQL, Object[].class)
                .setParameter("start", start).setParameter("end", end)
                .getResultList();
    }

    /** Linha de SALES_COST_JPQL. */
    public Object[] custoVendido(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return entityManager.createQuery(SALES_COST_JPQL, Object[].class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getSingleResult();
    }

    /** Linha de RETURNS_COST_JPQL. */
    public Object[] custoDevolvido(LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return entityManager.createQuery(RETURNS_COST_JPQL, Object[].class)
                .setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa)
                .getSingleResult();
    }

    public List<Produto> precisamReposicao(Collection<CategoriaBebida> categorias) {
        return entityManager.createQuery(RESTOCK_JPQL, Produto.class)
                .setParameter("categorias", categorias)
                .getResultList();
    }

    private static Query periodo(Query query, LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return query.setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa);
    }
}
