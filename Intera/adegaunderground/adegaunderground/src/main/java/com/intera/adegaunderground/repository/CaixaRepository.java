package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.StatusCaixa;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CaixaRepository extends JpaRepository<Caixa, Integer> {

    /**
     * Descontos das vendas CONCLUIDAS de vários caixas numa consulta só (relatório, fechamento e listagem).
     * Pública para o teste que a compila contra o mapeamento. Usa o idx_evento_caixa (migration 010).
     */
    String DESCONTOS_JPQL = "select new com.intera.adegaunderground.repository.DescontosCaixa("
            + "e.idCaixa, sum(e.descontoValor), count(e)) from Evento e"
            + " where e.idCaixa in (:ids)"
            + " and e.tipo = com.intera.adegaunderground.entity.TipoEvento.VENDA"
            + " and e.status = com.intera.adegaunderground.entity.StatusVenda.CONCLUIDA"
            + " and e.descontoValor > 0"
            + " group by e.idCaixa";

    @Query(DESCONTOS_JPQL)
    List<DescontosCaixa> descontos(@Param("ids") Collection<Integer> ids);

    // Venda: trava compartilhada. Várias vendas entram no mesmo caixa ao mesmo tempo,
    // mas o fechamento (trava exclusiva) espera as vendas em andamento terminarem.
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from Caixa c where c.idCaixa = :id")
    Optional<Caixa> findParaVenda(@Param("id") Integer id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Caixa c where c.idCaixa = :id")
    Optional<Caixa> findParaFechar(@Param("id") Integer id);

    // Sangria e entrada adicional: trava exclusiva, como o fechamento. Espera as vendas em andamento
    // (para o saldo em dinheiro estar completo) e serializa duas sangrias simultâneas.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Caixa c where c.idCaixa = :id")
    Optional<Caixa> findParaMovimentar(@Param("id") Integer id);

    @Query("select c from Caixa c join fetch c.responsavel where c.status = :status order by c.abertoEm")
    List<Caixa> findPorStatus(@Param("status") StatusCaixa status);

    /** Caixas abertos de um responsável (a abertura só deixa um por funcionário). */
    @Query("select c.idCaixa from Caixa c where c.responsavel.idFuncionario = :idFuncionario"
            + " and c.status = com.intera.adegaunderground.entity.StatusCaixa.ABERTO order by c.idCaixa desc")
    List<Integer> idsAbertosDoResponsavel(@Param("idFuncionario") Integer idFuncionario);

    boolean existsByResponsavelIdFuncionarioAndStatus(Integer idFuncionario, StatusCaixa status);

    // Fórmula única do esperado, definida na view do banco (migration 006; a 016 soma o fiado recebido em dinheiro).
    @Query(value = "select valor_esperado_calculado from vw_caixa_resumo where id_caixa = :id", nativeQuery = true)
    BigDecimal calcularValorEsperado(@Param("id") Integer id);

    @Query(value = "select id_caixa as idCaixa, recebimentos_dinheiro as recebimentosDinheiro,"
            + " recebimentos_eletronicos as recebimentosEletronicos,"
            + " entradas_adicionais as entradasAdicionais, sangrias as sangrias,"
            + " devolucoes_dinheiro as devolucoesDinheiro, valor_esperado_calculado as valorEsperado,"
            + " recebimentos_fiado_dinheiro as recebimentosFiadoDinheiro,"
            + " recebimentos_fiado_eletronicos as recebimentosFiadoEletronicos"
            + " from vw_caixa_resumo where id_caixa = :id", nativeQuery = true)
    Optional<ResumoCaixa> resumo(@Param("id") Integer id);

    // Resumo de vários caixas de uma vez (uma consulta por página da listagem).
    @Query(value = "select id_caixa as idCaixa, recebimentos_dinheiro as recebimentosDinheiro,"
            + " recebimentos_eletronicos as recebimentosEletronicos,"
            + " entradas_adicionais as entradasAdicionais, sangrias as sangrias,"
            + " devolucoes_dinheiro as devolucoesDinheiro, valor_esperado_calculado as valorEsperado,"
            + " recebimentos_fiado_dinheiro as recebimentosFiadoDinheiro,"
            + " recebimentos_fiado_eletronicos as recebimentosFiadoEletronicos"
            + " from vw_caixa_resumo where id_caixa in (:ids)", nativeQuery = true)
    List<ResumoCaixa> resumos(@Param("ids") Collection<Integer> ids);
}
