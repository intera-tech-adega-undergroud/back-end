package com.intera.adegaunderground.repository;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Consultas do extrato de fiado do cliente (D-U). JPQL públicas para o teste que as compila contra o mapeamento.
 * Eventos pelo idx_evento_cliente_data (tbl_cliente_id_cliente, data_hora_evento) da migration 017; pagamentos
 * pelo idx_evento_pagamento_evento; devoluções pelo idx_devolucao_evento.
 */
@Repository
public class ExtratoFiadoQueryRepository {

    /** Vendas e recebimentos do cliente a partir de {@code start} (nulo = desde o início), do mais novo ao mais antigo. */
    public static final String EVENTOS_JPQL = """
            SELECT new com.intera.adegaunderground.repository.ExtratoEventoLinha(
                e.idEvento,
                e.tipo,
                e.status,
                e.dataHoraEvento,
                e.total,
                e.pago,
                e.formaPagamento,
                e.descricao,
                e.idCaixa,
                f.idFuncionario,
                f.nomeUsuario,
                e.canceladoEm,
                e.motivoCancelamento,
                (SELECT COALESCE(SUM(p.valorAplicado), 0) FROM EventoPagamento p JOIN p.formaPagamento fp
                  WHERE p.evento = e AND fp.geraSaldoDevedor = true),
                (SELECT COUNT(p2) FROM EventoPagamento p2 WHERE p2.evento = e)
            )
            FROM Evento e
            JOIN e.funcionario f
            WHERE e.cliente.idCliente = :idCliente
              AND e.tipo IN (com.intera.adegaunderground.entity.TipoEvento.VENDA,
                             com.intera.adegaunderground.entity.TipoEvento.RECEBIMENTO)
              AND (:start IS NULL OR e.dataHoraEvento >= :start)
            ORDER BY e.dataHoraEvento DESC, e.idEvento DESC
            """;

    /** Devoluções reembolsadas em forma que gera saldo devedor, das vendas do cliente, a partir de {@code start}. */
    public static final String DEVOLUCOES_JPQL = """
            SELECT new com.intera.adegaunderground.repository.ExtratoDevolucaoLinha(
                d.idDevolucao,
                d.idEvento,
                d.criadoEm,
                d.valorTotal,
                c.idCaixa,
                fu.idFuncionario,
                fu.nomeUsuario,
                d.motivo
            )
            FROM Devolucao d
            JOIN d.funcionario fu
            JOIN d.formaReembolso fr
            JOIN d.caixa c
            JOIN Evento e ON e.idEvento = d.idEvento
            WHERE e.cliente.idCliente = :idCliente
              AND fr.geraSaldoDevedor = true
              AND (:start IS NULL OR d.criadoEm >= :start)
            ORDER BY d.criadoEm DESC, d.idDevolucao DESC
            """;

    private final EntityManager entityManager;

    public ExtratoFiadoQueryRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public List<ExtratoEventoLinha> eventos(Integer idCliente, LocalDateTime start) {
        return entityManager.createQuery(EVENTOS_JPQL, ExtratoEventoLinha.class)
                .setParameter("idCliente", idCliente)
                .setParameter("start", start)
                .getResultList();
    }

    public List<ExtratoDevolucaoLinha> devolucoesEmFiado(Integer idCliente, LocalDateTime start) {
        return entityManager.createQuery(DEVOLUCOES_JPQL, ExtratoDevolucaoLinha.class)
                .setParameter("idCliente", idCliente)
                .setParameter("start", start)
                .getResultList();
    }
}
