package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Devolucao;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record DevolucaoDTO(
        Integer id,
        Integer idEvento,
        Integer idCaixa,
        Integer idFuncionario,
        String funcionario,
        String formaReembolso,
        String motivo,
        BigDecimal valorTotal,
        LocalDateTime criadoEm,
        List<Item> itens
) {
    public record Item(Integer idProduto, Integer quantidade, BigDecimal valor, Boolean retornaEstoque) {
    }

    public static DevolucaoDTO de(Devolucao d) {
        return new DevolucaoDTO(
                d.getIdDevolucao(),
                d.getIdEvento(),
                d.getCaixa().getIdCaixa(),
                d.getFuncionario().getIdFuncionario(),
                d.getFuncionario().getNomeUsuario(),
                d.getFormaReembolso().getCodigo(),
                d.getMotivo(),
                d.getValorTotal(),
                d.getCriadoEm(),
                d.getItens().stream()
                        .map(i -> new Item(i.getIdProduto(), i.getQuantidade(), i.getValor(), i.getRetornaEstoque()))
                        .toList()
        );
    }
}
