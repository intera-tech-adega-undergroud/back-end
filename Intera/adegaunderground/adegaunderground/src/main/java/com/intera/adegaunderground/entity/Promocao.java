package com.intera.adegaunderground.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Promoção automática por item (migration 018, D-Q = 1). {@code tipoBeneficio} é texto (VARCHAR + CHECK no banco):
 * cada tipo tem uma estratégia ({@code BeneficioPromocao}); um tipo novo = uma classe nova + troca do CHECK.
 * Vigência semiaberta: vale de {@code inicioVigencia} (incluído) até {@code fimVigencia} (excluído).
 */
@Entity
@Table(name = "promocao")
public class Promocao {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_promocao")
    private Integer idPromocao;

    @Column(nullable = false, length = 100)
    private String nome;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AlvoPromocao alvo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_produto")
    private Produto produto;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_categoria")
    private Categoria categoria;

    @Column(name = "tipo_beneficio", nullable = false, length = 30)
    private String tipoBeneficio;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal valor;

    @Column(name = "inicio_vigencia", nullable = false)
    private LocalDateTime inicioVigencia;

    @Column(name = "fim_vigencia", nullable = false)
    private LocalDateTime fimVigencia;

    @Column(nullable = false)
    private Boolean ativo = true;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_funcionario_criador", nullable = false)
    private Funcionario criador;

    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm;

    /** Vigente no instante: ativa e {@code inicio <= agora < fim}. */
    public boolean vigenteEm(LocalDateTime agora) {
        return Boolean.TRUE.equals(ativo) && !agora.isBefore(inicioVigencia) && agora.isBefore(fimVigencia);
    }

    public Integer getIdPromocao() { return idPromocao; }
    public void setIdPromocao(Integer idPromocao) { this.idPromocao = idPromocao; }
    public String getNome() { return nome; }
    public void setNome(String nome) { this.nome = nome; }
    public AlvoPromocao getAlvo() { return alvo; }
    public void setAlvo(AlvoPromocao alvo) { this.alvo = alvo; }
    public Produto getProduto() { return produto; }
    public void setProduto(Produto produto) { this.produto = produto; }
    public Categoria getCategoria() { return categoria; }
    public void setCategoria(Categoria categoria) { this.categoria = categoria; }
    public String getTipoBeneficio() { return tipoBeneficio; }
    public void setTipoBeneficio(String tipoBeneficio) { this.tipoBeneficio = tipoBeneficio; }
    public BigDecimal getValor() { return valor; }
    public void setValor(BigDecimal valor) { this.valor = valor; }
    public LocalDateTime getInicioVigencia() { return inicioVigencia; }
    public void setInicioVigencia(LocalDateTime inicioVigencia) { this.inicioVigencia = inicioVigencia; }
    public LocalDateTime getFimVigencia() { return fimVigencia; }
    public void setFimVigencia(LocalDateTime fimVigencia) { this.fimVigencia = fimVigencia; }
    public Boolean getAtivo() { return ativo; }
    public void setAtivo(Boolean ativo) { this.ativo = ativo; }
    public Funcionario getCriador() { return criador; }
    public void setCriador(Funcionario criador) { this.criador = criador; }
    public LocalDateTime getCriadoEm() { return criadoEm; }
    public void setCriadoEm(LocalDateTime criadoEm) { this.criadoEm = criadoEm; }
}
