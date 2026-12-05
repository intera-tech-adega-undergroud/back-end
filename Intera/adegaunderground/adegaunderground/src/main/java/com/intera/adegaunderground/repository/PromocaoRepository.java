package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Promocao;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PromocaoRepository extends JpaRepository<Promocao, Integer> {

    /** Vigentes no instante (ativa, inicio ≤ agora < fim). Usa idx_promocao_vigencia (018). */
    String VIGENTES = " p.ativo = true AND p.inicioVigencia <= :agora AND p.fimVigencia > :agora ";

    /** Promoções vigentes que podem valer para os produtos/categorias da venda. */
    String VIGENTES_PARA_JPQL = "SELECT p FROM Promocao p LEFT JOIN FETCH p.produto LEFT JOIN FETCH p.categoria"
            + " WHERE" + VIGENTES
            + " AND ((p.alvo = com.intera.adegaunderground.entity.AlvoPromocao.PRODUTO AND p.produto.idProduto IN :produtos)"
            + " OR (p.alvo = com.intera.adegaunderground.entity.AlvoPromocao.CATEGORIA AND p.categoria.idCategoria IN :categorias))";

    String VIGENTES_JPQL = "SELECT p FROM Promocao p LEFT JOIN FETCH p.produto LEFT JOIN FETCH p.categoria"
            + " WHERE" + VIGENTES;

    /**
     * Listagem com filtros opcionais: só vigentes, por produto (alvo PRODUTO daquele produto) e por categoria
     * (alvo CATEGORIA daquela categoria). Da mais recente para a mais antiga (início, id).
     */
    String LISTAGEM_JPQL = "SELECT p FROM Promocao p LEFT JOIN FETCH p.produto LEFT JOIN FETCH p.categoria"
            + " LEFT JOIN FETCH p.criador"
            + " WHERE (:vigentes = false OR (" + VIGENTES + "))"
            + " AND (:idProduto IS NULL OR p.produto.idProduto = :idProduto)"
            + " AND (:idCategoria IS NULL OR p.categoria.idCategoria = :idCategoria)"
            + " ORDER BY p.inicioVigencia DESC, p.idPromocao DESC";

    @Query(VIGENTES_PARA_JPQL)
    List<Promocao> vigentesPara(@Param("produtos") Collection<Integer> produtos,
                                @Param("categorias") Collection<Integer> categorias,
                                @Param("agora") LocalDateTime agora);

    @Query(VIGENTES_JPQL)
    List<Promocao> vigentes(@Param("agora") LocalDateTime agora);

    @Query(LISTAGEM_JPQL)
    List<Promocao> listar(@Param("vigentes") boolean vigentes, @Param("agora") LocalDateTime agora,
                          @Param("idProduto") Integer idProduto, @Param("idCategoria") Integer idCategoria);

    @Query("SELECT p FROM Promocao p LEFT JOIN FETCH p.produto LEFT JOIN FETCH p.categoria LEFT JOIN FETCH p.criador"
            + " WHERE p.idPromocao = :id")
    Optional<Promocao> buscar(@Param("id") Integer id);
}
