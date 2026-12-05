package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.dto.HistoricoPrecoDTO;
import com.intera.adegaunderground.entity.HistoricoPrecoProduto;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface HistoricoPrecoRepository extends JpaRepository<HistoricoPrecoProduto, Integer> {

    /**
     * Histórico de um produto num período [start, end), do mais recente para o mais antigo (empate: a linha
     * gravada depois primeiro). Usa o idx_historico_preco_produto_data (migration 007). Pública para o teste
     * que a compila contra o mapeamento.
     */
    String HISTORICO_JPQL = "select new com.intera.adegaunderground.dto.HistoricoPrecoDTO("
            + "h.precoAnterior, h.precoNovo, f.idFuncionario, f.nomeUsuario, h.alteradoEm, h.origem)"
            + " from HistoricoPrecoProduto h left join h.funcionario f"
            + " where h.idProduto = :idProduto and h.alteradoEm >= :start and h.alteradoEm < :end"
            + " order by h.alteradoEm desc, h.id desc";

    @Query(HISTORICO_JPQL)
    List<HistoricoPrecoDTO> doProduto(@Param("idProduto") Integer idProduto,
                                      @Param("start") LocalDateTime start,
                                      @Param("end") LocalDateTime end);
}
