package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Devolucao;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface DevolucaoRepository extends JpaRepository<Devolucao, Integer> {

    boolean existsByIdEvento(Integer idEvento);

    /** Quantidade já devolvida por produto, somando todas as devoluções da venda: [idProduto, quantidade]. */
    @Query("select i.idProduto, sum(i.quantidade) from DevolucaoItem i"
            + " where i.devolucao.idEvento = :idEvento group by i.idProduto")
    List<Object[]> quantidadesDevolvidas(@Param("idEvento") Integer idEvento);

    @Query("select coalesce(sum(d.valorTotal), 0) from Devolucao d where d.idEvento = :idEvento")
    BigDecimal valorDevolvido(@Param("idEvento") Integer idEvento);
}
