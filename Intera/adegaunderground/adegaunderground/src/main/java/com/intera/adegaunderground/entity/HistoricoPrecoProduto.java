package com.intera.adegaunderground.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Linha do histórico de preços (historico_preco_produto, migrations 007/008). Só leitura: quem grava são as
 * triggers do banco quando tbl_produto.preco muda (o usuário vem de tbl_produto.preco_alterado_por).
 */
@Entity
@Immutable
@Table(name = "historico_preco_produto")
public class HistoricoPrecoProduto {

    @Id
    @Column(name = "id_historico_preco")
    private Integer id;

    @Column(name = "id_produto", nullable = false)
    private Integer idProduto;

    @Column(name = "preco_anterior", precision = 10, scale = 2)
    private BigDecimal precoAnterior;

    @Column(name = "preco_novo", nullable = false, precision = 10, scale = 2)
    private BigDecimal precoNovo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_funcionario")
    private Funcionario funcionario;

    @Column(name = "alterado_em", nullable = false)
    private LocalDateTime alteradoEm;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrigemPreco origem;

    public Integer getId() { return id; }
    public Integer getIdProduto() { return idProduto; }
    public BigDecimal getPrecoAnterior() { return precoAnterior; }
    public BigDecimal getPrecoNovo() { return precoNovo; }
    public Funcionario getFuncionario() { return funcionario; }
    public LocalDateTime getAlteradoEm() { return alteradoEm; }
    public OrigemPreco getOrigem() { return origem; }
}
