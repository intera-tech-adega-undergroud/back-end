package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.StatusBebida;
import com.intera.adegaunderground.entity.UnidadeBebida;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.List;

public interface UnidadeBebidaRepository extends JpaRepository<UnidadeBebida, Integer> {
    List<UnidadeBebida> findByStatus(StatusBebida status);

    /** Garrafa com trava exclusiva (saída de ml e ajuste): espera vendas de dose em andamento nela. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UnidadeBebida u where u.idUnidadeBebida = :id")
    Optional<UnidadeBebida> findParaMovimentar(@Param("id") Integer id);

    /** Id do produto da garrafa, sem carregar nem travar a garrafa (a saída trava o produto antes dela). */
    @Query("select u.produto.idProduto from UnidadeBebida u where u.idUnidadeBebida = :id")
    Optional<Integer> findIdProduto(@Param("id") Integer id);

    // Leituras com trava (SELECT ... FOR UPDATE): leem o dado mais recente já confirmado e impedem
    // que duas vendas simultâneas consumam o mesmo ml.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<UnidadeBebida>
    findFirstByProduto_IdProdutoAndStatusAndMlAtualGreaterThanOrderByIdUnidadeBebidaAsc(
            Integer idProduto, StatusBebida status, Integer mlAtual);

    /**
     * Garrafas dos produtos nos status pedidos, travadas (FOR UPDATE) em ordem crescente de id numa consulta só
     * (perda/amostra de drink: trava antes de somar o ml disponível).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<UnidadeBebida> findByProduto_IdProdutoInAndStatusInOrderByIdUnidadeBebidaAsc(
            java.util.Collection<Integer> idsProduto, java.util.Collection<StatusBebida> status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<UnidadeBebida>
    findFirstByProduto_IdProdutoAndStatusOrderByIdUnidadeBebidaAsc(
            Integer idProduto,
            StatusBebida status
    );
}
