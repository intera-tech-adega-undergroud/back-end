package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Embalagem;
import com.intera.adegaunderground.entity.Produto;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProdutoRepository extends JpaRepository<Produto, Integer> {

    /** Produtos da listagem; ativo nulo conta como ativo (a coluna tem DEFAULT 1 e aceita NULL). */
    String LISTAGEM_JPQL = """
            SELECT p FROM Produto p
            WHERE (:incluirInativos = true OR p.ativo IS NULL OR p.ativo = true)
            ORDER BY p.idProduto ASC
            """;

    /** Busca por nome exato (sem diferenciar maiúsculas); com inativos, os ativos vêm primeiro. */
    String BUSCA_NOME_JPQL = """
            SELECT p FROM Produto p
            WHERE LOWER(p.nome) = LOWER(:nome)
              AND (:incluirInativos = true OR p.ativo IS NULL OR p.ativo = true)
            ORDER BY CASE WHEN p.ativo = false THEN 1 ELSE 0 END, p.idProduto ASC
            """;

    Optional<Object> findByNomeIgnoreCase(String nome);

    Optional<Object> findByNomeContainingAndEmbalagemAndAtivoTrue(
            String nome,
            Embalagem embalagem
    );

    @Query(LISTAGEM_JPQL)
    List<Produto> listar(@Param("incluirInativos") boolean incluirInativos);

    /** Lista porque, com a exclusão lógica, pode haver mais de um produto com o mesmo nome. */
    @Query(BUSCA_NOME_JPQL)
    List<Produto> buscarPorNome(@Param("nome") String nome, @Param("incluirInativos") boolean incluirInativos);

    /** Produto com trava exclusiva (SELECT ... FOR UPDATE), na mesma ordem de travas da venda: produto e depois garrafa. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Produto p where p.idProduto = :id")
    Optional<Produto> findParaMovimentar(@Param("id") Integer id);

    /** Produtos ativos alvo de alguma promoção (por id ou por categoria): base de GET /promocoes/vigentes. */
    String ALVOS_DE_PROMOCAO_JPQL = "select p from Produto p left join fetch p.categoria c"
            + " where (p.ativo is null or p.ativo = true) and (p.idProduto in :ids or c.idCategoria in :categorias)";

    @Query(ALVOS_DE_PROMOCAO_JPQL)
    List<Produto> alvosDePromocao(@Param("ids") java.util.Collection<Integer> ids,
                                  @Param("categorias") java.util.Collection<Integer> categorias);
}
