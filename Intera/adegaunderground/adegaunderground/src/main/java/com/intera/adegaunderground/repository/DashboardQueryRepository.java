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

    private static final String VENDAS_VALIDAS = """
            e.tipo = com.intera.adegaunderground.entity.TipoEvento.VENDA
              AND e.status = com.intera.adegaunderground.entity.StatusVenda.CONCLUIDA
              AND e.dataHoraEvento >= :start AND e.dataHoraEvento < :end
              AND (:idCaixa IS NULL OR e.idCaixa = :idCaixa)
            """;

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

    public List<Produto> precisamReposicao(Collection<CategoriaBebida> categorias) {
        return entityManager.createQuery(RESTOCK_JPQL, Produto.class)
                .setParameter("categorias", categorias)
                .getResultList();
    }

    private static Query periodo(Query query, LocalDateTime start, LocalDateTime end, Integer idCaixa) {
        return query.setParameter("start", start).setParameter("end", end).setParameter("idCaixa", idCaixa);
    }
}
