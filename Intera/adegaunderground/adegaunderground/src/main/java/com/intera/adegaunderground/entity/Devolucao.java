package com.intera.adegaunderground.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Devolução parcial de uma venda (migration 012): quais itens voltaram, por quem, quando, por quê e como o
 * cliente foi reembolsado. A venda continua CONCLUIDA. {@code caixa} é o caixa aberto em que a devolução foi
 * feita, que pode ser diferente do caixa da venda.
 */
@Entity
@Table(name = "devolucao")
public class Devolucao {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_devolucao")
    private Integer idDevolucao;

    @Column(name = "id_evento", nullable = false)
    private Integer idEvento;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "id_caixa", nullable = false)
    private Caixa caixa;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_funcionario", nullable = false)
    private Funcionario funcionario;

    @ManyToOne(optional = false)
    @JoinColumn(name = "id_forma_reembolso", nullable = false)
    private FormaPagamento formaReembolso;

    @Column(nullable = false, length = 255)
    private String motivo;

    @Column(name = "valor_total", nullable = false, precision = 10, scale = 2)
    private BigDecimal valorTotal;

    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm = LocalDateTime.now();

    @OneToMany(mappedBy = "devolucao", cascade = CascadeType.ALL)
    @OrderBy("idDevolucaoItem")
    private List<DevolucaoItem> itens = new ArrayList<>();

    public void adicionarItem(DevolucaoItem item) {
        item.setDevolucao(this);
        itens.add(item);
    }

    public Integer getIdDevolucao() { return idDevolucao; }
    public void setIdDevolucao(Integer idDevolucao) { this.idDevolucao = idDevolucao; }
    public Integer getIdEvento() { return idEvento; }
    public void setIdEvento(Integer idEvento) { this.idEvento = idEvento; }
    public Caixa getCaixa() { return caixa; }
    public void setCaixa(Caixa caixa) { this.caixa = caixa; }
    public Funcionario getFuncionario() { return funcionario; }
    public void setFuncionario(Funcionario funcionario) { this.funcionario = funcionario; }
    public FormaPagamento getFormaReembolso() { return formaReembolso; }
    public void setFormaReembolso(FormaPagamento formaReembolso) { this.formaReembolso = formaReembolso; }
    public String getMotivo() { return motivo; }
    public void setMotivo(String motivo) { this.motivo = motivo; }
    public BigDecimal getValorTotal() { return valorTotal; }
    public void setValorTotal(BigDecimal valorTotal) { this.valorTotal = valorTotal; }
    public LocalDateTime getCriadoEm() { return criadoEm; }
    public void setCriadoEm(LocalDateTime criadoEm) { this.criadoEm = criadoEm; }
    public List<DevolucaoItem> getItens() { return itens; }
}
