package com.intera.adegaunderground.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Movimento de dinheiro na gaveta fora das vendas: entrada adicional, sangria e devolução em dinheiro,
 * com usuário, horário e motivo. Só a devolução tem venda ({@code idEvento}); sangria e entrada nunca.
 * A devolução parcial também guarda {@code idDevolucao}; o cancelamento total não tem.
 */
@Entity
@Table(name = "movimento_caixa")
public class MovimentoCaixa {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_movimento_caixa")
    private Integer idMovimentoCaixa;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "id_caixa", nullable = false)
    private Caixa caixa;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TipoMovimentoCaixa tipo;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal valor;

    @Column(nullable = false, length = 255)
    private String motivo;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_funcionario", nullable = false)
    private Funcionario funcionario;

    @Column(name = "id_evento")
    private Integer idEvento;

    @Column(name = "id_devolucao")
    private Integer idDevolucao;

    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm = LocalDateTime.now();

    public Integer getIdMovimentoCaixa() { return idMovimentoCaixa; }
    public void setIdMovimentoCaixa(Integer idMovimentoCaixa) { this.idMovimentoCaixa = idMovimentoCaixa; }
    public Caixa getCaixa() { return caixa; }
    public void setCaixa(Caixa caixa) { this.caixa = caixa; }
    public TipoMovimentoCaixa getTipo() { return tipo; }
    public void setTipo(TipoMovimentoCaixa tipo) { this.tipo = tipo; }
    public BigDecimal getValor() { return valor; }
    public void setValor(BigDecimal valor) { this.valor = valor; }
    public String getMotivo() { return motivo; }
    public void setMotivo(String motivo) { this.motivo = motivo; }
    public Funcionario getFuncionario() { return funcionario; }
    public void setFuncionario(Funcionario funcionario) { this.funcionario = funcionario; }
    public Integer getIdEvento() { return idEvento; }
    public void setIdEvento(Integer idEvento) { this.idEvento = idEvento; }
    public Integer getIdDevolucao() { return idDevolucao; }
    public void setIdDevolucao(Integer idDevolucao) { this.idDevolucao = idDevolucao; }
    public LocalDateTime getCriadoEm() { return criadoEm; }
    public void setCriadoEm(LocalDateTime criadoEm) { this.criadoEm = criadoEm; }
}
