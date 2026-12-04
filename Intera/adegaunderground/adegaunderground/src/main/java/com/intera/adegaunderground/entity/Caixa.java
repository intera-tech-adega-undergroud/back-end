package com.intera.adegaunderground.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Turno de caixa. Pode haver vários abertos ao mesmo tempo, mas cada funcionário abre no máximo um
 * (regra do serviço). A venda grava o caixa em que foi feita.
 */
@Entity
@Table(name = "caixa")
public class Caixa {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_caixa")
    private Integer idCaixa;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_funcionario_responsavel", nullable = false)
    private Funcionario responsavel;

    @Column(name = "aberto_em", nullable = false)
    private LocalDateTime abertoEm = LocalDateTime.now();

    @Column(name = "fundo_inicial", nullable = false, precision = 10, scale = 2)
    private BigDecimal fundoInicial = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private StatusCaixa status = StatusCaixa.ABERTO;

    @Column(name = "fechado_em")
    private LocalDateTime fechadoEm;

    @ManyToOne
    @JoinColumn(name = "id_funcionario_fechamento")
    private Funcionario fechadoPor;

    @Column(name = "valor_esperado", precision = 10, scale = 2)
    private BigDecimal valorEsperado;

    @Column(name = "valor_contado", precision = 10, scale = 2)
    private BigDecimal valorContado;

    @Column(precision = 10, scale = 2)
    private BigDecimal diferenca;

    @Column(length = 255)
    private String observacao;

    public Integer getIdCaixa() { return idCaixa; }
    public void setIdCaixa(Integer idCaixa) { this.idCaixa = idCaixa; }
    public Funcionario getResponsavel() { return responsavel; }
    public void setResponsavel(Funcionario responsavel) { this.responsavel = responsavel; }
    public LocalDateTime getAbertoEm() { return abertoEm; }
    public void setAbertoEm(LocalDateTime abertoEm) { this.abertoEm = abertoEm; }
    public BigDecimal getFundoInicial() { return fundoInicial; }
    public void setFundoInicial(BigDecimal fundoInicial) { this.fundoInicial = fundoInicial; }
    public StatusCaixa getStatus() { return status; }
    public void setStatus(StatusCaixa status) { this.status = status; }
    public LocalDateTime getFechadoEm() { return fechadoEm; }
    public void setFechadoEm(LocalDateTime fechadoEm) { this.fechadoEm = fechadoEm; }
    public Funcionario getFechadoPor() { return fechadoPor; }
    public void setFechadoPor(Funcionario fechadoPor) { this.fechadoPor = fechadoPor; }
    public BigDecimal getValorEsperado() { return valorEsperado; }
    public void setValorEsperado(BigDecimal valorEsperado) { this.valorEsperado = valorEsperado; }
    public BigDecimal getValorContado() { return valorContado; }
    public void setValorContado(BigDecimal valorContado) { this.valorContado = valorContado; }
    public BigDecimal getDiferenca() { return diferenca; }
    public void setDiferenca(BigDecimal diferenca) { this.diferenca = diferenca; }
    public String getObservacao() { return observacao; }
    public void setObservacao(String observacao) { this.observacao = observacao; }
}
