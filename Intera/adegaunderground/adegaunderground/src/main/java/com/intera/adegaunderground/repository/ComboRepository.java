package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Combo;
import com.intera.adegaunderground.entity.ComboPK;
import com.intera.adegaunderground.entity.Produto;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

// Chave composta (@IdClass ComboPK).
public interface ComboRepository extends JpaRepository<Combo, ComboPK> {

    /** Composição de GET /combos/{id}, com o componente carregado, em ordem de id do componente. */
    String COMPONENTES_JPQL = """
            SELECT c FROM Combo c
            JOIN FETCH c.produtoFilho f
            LEFT JOIN FETCH f.categoria
            WHERE c.produtoPai.idProduto = :idCombo
            ORDER BY f.idProduto ASC
            """;

    /** Linhas de GET /combos, agrupadas por combo e depois por componente. */
    String LISTAGEM_JPQL = """
            SELECT c FROM Combo c
            JOIN FETCH c.produtoPai p
            LEFT JOIN FETCH p.categoria
            JOIN FETCH c.produtoFilho f
            LEFT JOIN FETCH f.categoria
            ORDER BY p.idProduto ASC, f.idProduto ASC
            """;

    String APAGAR_COMPONENTES_JPQL = "DELETE FROM Combo c WHERE c.produtoPai.idProduto = :idCombo";

    List<Combo> findByProdutoPai(Produto produtoPai);

    @Query(COMPONENTES_JPQL)
    List<Combo> componentes(@Param("idCombo") Integer idCombo);

    @Query(LISTAGEM_JPQL)
    List<Combo> listar();

    /**
     * Apaga a composição atual numa instrução só (antes de gravar a nova). Executa na hora, então as linhas novas
     * com a mesma chave não colidem com as antigas no flush.
     */
    @Modifying(flushAutomatically = true)
    @Query(APAGAR_COMPONENTES_JPQL)
    int apagarComponentes(@Param("idCombo") Integer idCombo);
}
