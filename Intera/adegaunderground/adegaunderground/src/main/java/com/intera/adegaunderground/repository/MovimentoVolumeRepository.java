package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.MovimentoVolume;
import com.intera.adegaunderground.entity.TipoMovimentoVolume;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface MovimentoVolumeRepository extends JpaRepository<MovimentoVolume, Integer> {
    List<MovimentoVolume> findByIdEventoOrderByIdAsc(Integer idEvento);

    /** Movimentos de uma garrafa, do mais recente para o mais antigo (o id segue a ordem de gravação). */
    List<MovimentoVolume> findByIdUnidadeBebidaOrderByIdDesc(Integer idUnidadeBebida);

    boolean existsByIdUnidadeBebida(Integer idUnidadeBebida);

    /**
     * Resumo por tipo no período [start, end) (limites nulos são ignorados): tipo, soma dos custo_total não nulos,
     * nº de movimentos e nº de movimentos com custo.
     */
    String RESUMO_POR_TIPO_JPQL = """
            SELECT m.tipo, SUM(m.custoTotal), COUNT(m), COUNT(m.custoTotal)
            FROM MovimentoVolume m
            WHERE m.tipo IN :tipos
              AND (:start IS NULL OR m.criadoEm >= :start)
              AND (:end IS NULL OR m.criadoEm < :end)
            GROUP BY m.tipo
            """;

    @Query(RESUMO_POR_TIPO_JPQL)
    List<Object[]> resumoPorTipo(@Param("tipos") Collection<TipoMovimentoVolume> tipos,
                                 @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
}
