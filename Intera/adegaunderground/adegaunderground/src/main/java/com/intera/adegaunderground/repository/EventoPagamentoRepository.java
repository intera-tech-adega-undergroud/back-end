package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import com.intera.adegaunderground.entity.EventoPagamento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface EventoPagamentoRepository extends JpaRepository<EventoPagamento, Integer> {
    List<EventoPagamento> findByEvento_IdEvento(Integer idEvento);

    @Query("select p from EventoPagamento p join fetch p.formaPagamento"
            + " where p.evento.idEvento = :idEvento order by p.idPagamento")
    List<EventoPagamento> findDivisaoDaVenda(@Param("idEvento") Integer idEvento);

    // Divisão do pagamento de várias vendas de uma vez (uma consulta por página do histórico).
    @Query("select p from EventoPagamento p join fetch p.formaPagamento"
            + " where p.evento.idEvento in :ids order by p.evento.idEvento, p.idPagamento")
    List<EventoPagamento> findDivisaoDasVendas(@Param("ids") Collection<Integer> ids);

    // Mesma base das colunas de venda da vw_caixa_resumo (016): pagamentos das VENDAS do caixa (inclusive
    // canceladas, cujo estorno em dinheiro entra como movimento de caixa), pelo valor aplicado. Recebimento de
    // fiado fica de fora: aparece em recebimentosFiadoDinheiro/Eletronicos (senão contaria duas vezes na tela).
    String TOTAIS_POR_FORMA_JPQL = "select new com.intera.adegaunderground.dto.TotalFormaPagamentoDTO("
            + " f.codigo, f.descricao, f.ehDinheiro, f.geraSaldoDevedor, count(p), sum(p.valorAplicado), sum(p.troco))"
            + " from EventoPagamento p join p.formaPagamento f join p.evento e"
            + " where e.caixa.idCaixa = :idCaixa"
            + " and e.tipo = com.intera.adegaunderground.entity.TipoEvento.VENDA"
            + " group by f.idFormaPagamento, f.codigo, f.descricao, f.ehDinheiro, f.geraSaldoDevedor"
            + " order by f.idFormaPagamento";

    @Query(TOTAIS_POR_FORMA_JPQL)
    List<TotalFormaPagamentoDTO> totaisPorFormaNoCaixa(@Param("idCaixa") Integer idCaixa);
}
