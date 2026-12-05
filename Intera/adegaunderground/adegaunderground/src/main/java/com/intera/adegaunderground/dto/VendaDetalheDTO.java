package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Evento;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Detalhamento de uma venda, com a divisão do pagamento. {@code formaPagamento} é o texto legado
 * (ex.: "DINHEIRO + PIX"); a divisão real fica em {@code pagamentos}, vazia nas vendas antigas.
 * {@code idFuncionarioDesconto}/{@code funcionarioDesconto}: quem concedeu o desconto; nulos em venda sem desconto.
 */
public record VendaDetalheDTO(
        Integer id,
        LocalDateTime dataHora,
        String status,
        Integer idCaixa,
        Integer idResponsavel,
        String responsavel,
        Integer idCliente,
        String cliente,
        String formaPagamento,
        Boolean pago,
        BigDecimal subtotal,
        String descontoTipo,
        BigDecimal descontoPercentual,
        BigDecimal descontoValor,
        Integer idFuncionarioDesconto,
        String funcionarioDesconto,
        BigDecimal total,
        Boolean valoresEstimados,
        LocalDateTime canceladoEm,
        String motivoCancelamento,
        Integer idFuncionarioCancelamento,
        String funcionarioCancelamento,
        List<ItemVendaDetalheDTO> itens,
        List<PagamentoVendaDTO> pagamentos
) {
    public static VendaDetalheDTO de(Evento e, List<ItemVendaDetalheDTO> itens, List<PagamentoVendaDTO> pagamentos) {
        return new VendaDetalheDTO(
                e.getIdEvento(),
                e.getDataHoraEvento(),
                e.getStatus() == null ? null : e.getStatus().name(),
                e.getIdCaixa(),
                e.getFuncionario().getIdFuncionario(),
                e.getFuncionario().getNomeUsuario(),
                e.getCliente() == null ? null : e.getCliente().getIdCliente(),
                e.getCliente() == null ? null : e.getCliente().getNome(),
                e.getFormaPagamento(),
                e.getPago(),
                e.getSubtotal(),
                e.getDescontoTipo() == null ? null : e.getDescontoTipo().name(),
                e.getDescontoPercentual(),
                e.getDescontoValor(),
                e.getFuncionarioDesconto() == null ? null : e.getFuncionarioDesconto().getIdFuncionario(),
                e.getFuncionarioDesconto() == null ? null : e.getFuncionarioDesconto().getNomeUsuario(),
                e.getTotal(),
                e.getValoresEstimados(),
                e.getCanceladoEm(),
                e.getMotivoCancelamento(),
                e.getFuncionarioCancelamento() == null ? null : e.getFuncionarioCancelamento().getIdFuncionario(),
                e.getFuncionarioCancelamento() == null ? null : e.getFuncionarioCancelamento().getNomeUsuario(),
                itens,
                pagamentos
        );
    }
}
