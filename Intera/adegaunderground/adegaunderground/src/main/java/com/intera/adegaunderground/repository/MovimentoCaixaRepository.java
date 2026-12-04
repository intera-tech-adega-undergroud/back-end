package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.MovimentoCaixa;
import com.intera.adegaunderground.entity.TipoMovimentoCaixa;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MovimentoCaixaRepository extends JpaRepository<MovimentoCaixa, Integer> {
    boolean existsByIdEventoAndTipo(Integer idEvento, TipoMovimentoCaixa tipo);

    /** Movimentos da gaveta (sangria, entrada, devolução) em ordem cronológica, com o funcionário. */
    @Query("select m from MovimentoCaixa m join fetch m.caixa join fetch m.funcionario "
            + "where m.caixa.idCaixa = :idCaixa order by m.criadoEm, m.idMovimentoCaixa")
    List<MovimentoCaixa> findDoCaixa(@Param("idCaixa") Integer idCaixa);
}
