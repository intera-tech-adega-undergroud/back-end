package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.StatusCaixa;
import com.intera.adegaunderground.entity.TipoEvento;
import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public class CursorQueryRepository {

    /** Consulta do histórico de vendas (pública para o teste que a compila contra o mapeamento). */
    public static final String SALES_HISTORY_JPQL = """
            SELECT new com.intera.adegaunderground.repository.VendaHistoricoLinha(
                e.idEvento,
                e.dataHoraEvento,
                e.status,
                f.idFuncionario,
                f.nomeUsuario,
                e.idCaixa,
                e.total,
                e.descontoValor,
                e.formaPagamento,
                e.valoresEstimados
            )
            FROM Evento e
            JOIN e.funcionario f
            WHERE e.tipo = com.intera.adegaunderground.entity.TipoEvento.VENDA
              AND (:before = 0 OR e.idEvento < :before)
              AND (:idVenda IS NULL OR e.idEvento = :idVenda)
              AND (:start IS NULL OR e.dataHoraEvento >= :start)
              AND (:end IS NULL OR e.dataHoraEvento < :end)
              AND (:idResponsavel IS NULL OR f.idFuncionario = :idResponsavel)
              AND (:idCaixa IS NULL OR e.idCaixa = :idCaixa)
            ORDER BY e.idEvento DESC
            """;

    /** Listagem de caixas (pública para o teste que a compila contra o mapeamento). */
    public static final String REGISTERS_JPQL = """
            SELECT c
            FROM Caixa c
            JOIN FETCH c.responsavel r
            WHERE (:before = 0 OR c.idCaixa < :before)
              AND (:status IS NULL OR c.status = :status)
              AND (:start IS NULL OR c.abertoEm >= :start)
              AND (:end IS NULL OR c.abertoEm < :end)
              AND (:idResponsavel IS NULL OR r.idFuncionario = :idResponsavel)
            ORDER BY c.idCaixa DESC
            """;

    private final EntityManager entityManager;

    public CursorQueryRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** Estoque paginado (pública para o teste que a compila contra o mapeamento). */
    public static final String STOCK_JPQL = """
            SELECT p
            FROM Produto p
            LEFT JOIN FETCH p.categoria
            WHERE p.idProduto > :after
              AND (
                :search = ''
                OR LOCATE(:search, LOWER(p.nome)) > 0
              )
              AND (:incluirInativos = true OR p.ativo IS NULL OR p.ativo = true)
            ORDER BY p.idProduto ASC
            """;

    public List<Produto> findStockAfter(
            int after,
            int limit,
            String search,
            boolean incluirInativos
    ) {
        return entityManager.createQuery(STOCK_JPQL, Produto.class)
                .setParameter("after", after)
                .setParameter("search", search)
                .setParameter("incluirInativos", incluirInativos)
                .setMaxResults(limit + 1)
                .getResultList();
    }

    /**
     * Livro de estoque em unidades (pública para o teste que a compila contra o mapeamento). O responsável é
     * LEFT JOIN: venda antiga e movimentos sem usuário têm id_funcionario nulo.
     */
    public static final String STOCK_MOVEMENTS_JPQL = """
            SELECT new com.intera.adegaunderground.repository.MovimentoEstoqueLinha(
                m.id,
                m.idProduto,
                p.nome,
                m.tipo,
                m.quantidadeDelta,
                m.saldoAnterior,
                m.saldoPosterior,
                m.idFuncionario,
                f.nomeUsuario,
                m.motivo,
                m.idEvento,
                m.criadoEm,
                m.custoTotal
            )
            FROM MovimentoEstoque m
            JOIN Produto p ON p.idProduto = m.idProduto
            LEFT JOIN Funcionario f ON f.idFuncionario = m.idFuncionario
            WHERE (:before = 0 OR m.id < :before)
              AND (:idProduto IS NULL OR m.idProduto = :idProduto)
              AND (:tipo IS NULL OR m.tipo = :tipo)
              AND (:start IS NULL OR m.criadoEm >= :start)
              AND (:end IS NULL OR m.criadoEm < :end)
              AND (:idFuncionario IS NULL OR m.idFuncionario = :idFuncionario)
            ORDER BY m.id DESC
            """;

    /**
     * Movimentos de estoque do mais novo para o mais antigo (por id). {@code before} = 0 é a primeira página.
     * Filtros nulos são ignorados; o período é [start, end).
     */
    public List<MovimentoEstoqueLinha> findStockMovementsBefore(
            int before,
            int limit,
            Integer idProduto,
            TipoMovimentoEstoque tipo,
            LocalDateTime start,
            LocalDateTime end,
            Integer idFuncionario
    ) {
        return entityManager.createQuery(STOCK_MOVEMENTS_JPQL, MovimentoEstoqueLinha.class)
                .setParameter("before", before)
                .setParameter("idProduto", idProduto)
                .setParameter("tipo", tipo)
                .setParameter("start", start)
                .setParameter("end", end)
                .setParameter("idFuncionario", idFuncionario)
                .setMaxResults(limit + 1)
                .getResultList();
    }

    public List<Object[]> findCreditAfter(
            int after,
            int limit,
            String status,
            LocalDateTime start,
            LocalDateTime end
    ) {
        return entityManager.createQuery("""
                SELECT
                    c.idCliente,
                    c.nome,
                    c.saldoDevedor,
                    MAX(e.dataHoraEvento)
                FROM Cliente c
                LEFT JOIN Evento e ON e.cliente = c
                WHERE c.idCliente > :after
                  AND (
                    :status = 'Todos'
                    OR (
                        :status = 'Em Aberto'
                        AND COALESCE(c.saldoDevedor, 0) > 0
                    )
                    OR (
                        :status = 'Pagos'
                        AND COALESCE(c.saldoDevedor, 0) <= 0
                    )
                  )
                  AND (
                    :start IS NULL
                    OR e.dataHoraEvento >= :start
                  )
                  AND (
                    :end IS NULL
                    OR e.dataHoraEvento < :end
                  )
                GROUP BY
                    c.idCliente,
                    c.nome,
                    c.saldoDevedor
                ORDER BY c.idCliente ASC
                """, Object[].class)
                .setParameter("after", after)
                .setParameter("status", status)
                .setParameter("start", start)
                .setParameter("end", end)
                .setMaxResults(limit + 1)
                .getResultList();
    }

    /**
     * Histórico de vendas, da mais nova para a mais antiga (por número da venda). {@code before} = 0 é a
     * primeira página; senão traz só vendas com número menor. Filtros nulos são ignorados; o período é
     * [start, end). Inclui vendas canceladas.
     */
    public List<VendaHistoricoLinha> findSalesBefore(
            int before,
            int limit,
            Integer idVenda,
            LocalDateTime start,
            LocalDateTime end,
            Integer idResponsavel,
            Integer idCaixa
    ) {
        return entityManager.createQuery(SALES_HISTORY_JPQL, VendaHistoricoLinha.class)
                .setParameter("before", before)
                .setParameter("idVenda", idVenda)
                .setParameter("start", start)
                .setParameter("end", end)
                .setParameter("idResponsavel", idResponsavel)
                .setParameter("idCaixa", idCaixa)
                .setMaxResults(limit + 1)
                .getResultList();
    }

    /**
     * Caixas do mais novo para o mais antigo (por id, que segue a ordem de abertura). {@code before} = 0 é a
     * primeira página. Filtros nulos são ignorados; o período de abertura é [start, end).
     */
    public List<Caixa> findRegistersBefore(
            int before,
            int limit,
            StatusCaixa status,
            LocalDateTime start,
            LocalDateTime end,
            Integer idResponsavel
    ) {
        return entityManager.createQuery(REGISTERS_JPQL, Caixa.class)
                .setParameter("before", before)
                .setParameter("status", status)
                .setParameter("start", start)
                .setParameter("end", end)
                .setParameter("idResponsavel", idResponsavel)
                .setMaxResults(limit + 1)
                .getResultList();
    }

    /** Consulta de GET /eventos/paginados (main), pública para o teste que a compila contra o mapeamento. */
    public static final String SALES_AFTER_JPQL = """
                SELECT
                    e.idEvento,
                    e.dataHoraEvento,
                    e.formaPagamento,
                    e.pago,
                    c.nome,
                    f.nomeUsuario
                FROM Evento e
                LEFT JOIN e.cliente c
                JOIN e.funcionario f
                WHERE e.tipo = :tipo
                  AND e.idEvento > :after
                  AND (
                    :start IS NULL
                    OR e.dataHoraEvento >= :start
                  )
                  AND (
                    :end IS NULL
                    OR e.dataHoraEvento < :end
                  )
                ORDER BY e.idEvento ASC
                """;

    /** Vendas do tipo informado, da mais antiga para a mais nova (contrato de GET /eventos/paginados da main). */
    public List<Object[]> findSalesAfter(
            int after,
            int limit,
            TipoEvento tipo,
            LocalDateTime start,
            LocalDateTime end
    ) {
        return entityManager.createQuery(SALES_AFTER_JPQL, Object[].class)
                .setParameter("tipo", tipo)
                .setParameter("after", after)
                .setParameter("start", start)
                .setParameter("end", end)
                .setMaxResults(limit + 1)
                .getResultList();
    }

    public BigDecimal sumOutstandingCredit() {
        BigDecimal total = entityManager.createQuery("""
                SELECT SUM(c.saldoDevedor)
                FROM Cliente c
                WHERE c.saldoDevedor > 0
                """, BigDecimal.class)
                .getSingleResult();

        return total == null ? BigDecimal.ZERO : total;
    }
}