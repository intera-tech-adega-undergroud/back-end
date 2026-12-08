package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.AlvoPromocao;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.Promocao;
import com.intera.adegaunderground.repository.PromocaoRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Escolhe e calcula a promoção de cada produto (D-Q = 1). É o mesmo código na venda e no GET /promocoes/vigentes
 * (o back é a fonte da verdade do preço promocional).
 *
 * <p>Regra de escolha, por produto: só promoções vigentes (ativa, início ≤ agora < fim, relógio do servidor);
 * promoção do PRODUTO vence a da CATEGORIA (mesmo que a da categoria dê mais desconto); no mesmo nível, a de
 * maior desconto por unidade sobre o preço cheio atual; empate, a de menor id (a cadastrada primeiro). O desconto
 * por unidade é limitado ao preço (preço final ≥ 0). Promoção cujo desconto arredonda para 0,00 é ignorada.
 */
@Component
public class PromocaoAplicador {

    private final PromocaoRepository promocaoRepository;
    private final BeneficiosPromocao beneficios;

    public PromocaoAplicador(PromocaoRepository promocaoRepository, BeneficiosPromocao beneficios) {
        this.promocaoRepository = promocaoRepository;
        this.beneficios = beneficios;
    }

    /** Preço de um item: cheio, desconto por unidade, preço cobrado e a promoção (null sem promoção). */
    public record PrecoItem(BigDecimal precoCheio, BigDecimal descontoPorUnidade, BigDecimal precoUnitario,
                            Promocao promocao) {
        public static PrecoItem semPromocao(BigDecimal precoCheio) {
            return new PrecoItem(precoCheio, BigDecimal.ZERO.setScale(2), precoCheio, null);
        }
    }

    /**
     * Promoções aplicáveis aos produtos, por id do produto. Produto sem promoção não entra no mapa (quem chama
     * usa {@link PrecoItem#semPromocao}). Uma consulta só para a venda inteira.
     */
    public Map<Integer, PrecoItem> precos(Collection<Produto> produtos, LocalDateTime agora) {
        if (produtos.isEmpty()) {
            return Map.of();
        }
        Set<Integer> ids = produtos.stream().map(Produto::getIdProduto).collect(Collectors.toSet());
        Set<Integer> categorias = produtos.stream().map(PromocaoAplicador::idCategoria).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (categorias.isEmpty()) {
            categorias = Set.of(-1);   // IN () vazio não é aceito em todo banco
        }
        return calcular(produtos, promocaoRepository.vigentesPara(ids, categorias, agora), agora);
    }

    /** Mesma regra de {@link #precos}, com as promoções já carregadas. */
    public Map<Integer, PrecoItem> calcular(Collection<Produto> produtos, List<Promocao> promocoes, LocalDateTime agora) {
        Map<Integer, PrecoItem> resultado = new HashMap<>();
        for (Produto produto : produtos) {
            escolher(produto, promocoes, agora).ifPresent(p -> resultado.put(produto.getIdProduto(), p));
        }
        return resultado;
    }

    Optional<PrecoItem> escolher(Produto produto, List<Promocao> promocoes, LocalDateTime agora) {
        BigDecimal cheio = precoCheio(produto);
        Optional<PrecoItem> doProduto = melhor(cheio, promocoes.stream()
                .filter(p -> p.vigenteEm(agora) && p.getAlvo() == AlvoPromocao.PRODUTO && p.getProduto() != null
                        && Objects.equals(p.getProduto().getIdProduto(), produto.getIdProduto()))
                .toList());
        if (doProduto.isPresent()) {
            return doProduto;
        }
        Integer categoria = idCategoria(produto);
        return melhor(cheio, promocoes.stream()
                .filter(p -> p.vigenteEm(agora) && p.getAlvo() == AlvoPromocao.CATEGORIA && p.getCategoria() != null
                        && categoria != null && Objects.equals(p.getCategoria().getIdCategoria(), categoria))
                .toList());
    }

    private Optional<PrecoItem> melhor(BigDecimal cheio, List<Promocao> candidatas) {
        return candidatas.stream()
                .map(p -> calcular(cheio, p))
                .filter(i -> i.descontoPorUnidade().signum() > 0)
                .max(Comparator.comparing(PrecoItem::descontoPorUnidade)
                        .thenComparing(i -> i.promocao().getIdPromocao(), Comparator.reverseOrder()));
    }

    /** Desconto por unidade da estratégia do tipo, em 2 casas e com teto no preço. */
    PrecoItem calcular(BigDecimal cheio, Promocao promocao) {
        BigDecimal desconto = beneficios.de(promocao.getTipoBeneficio())
                .descontoPorUnidade(cheio, promocao.getValor()).setScale(2, RoundingMode.HALF_UP).min(cheio);
        return new PrecoItem(cheio, desconto, cheio.subtract(desconto), promocao);
    }

    public static BigDecimal precoCheio(Produto produto) {
        return produto.getPreco().setScale(2, RoundingMode.HALF_UP);
    }

    private static Integer idCategoria(Produto produto) {
        return produto.getCategoria() == null ? null : produto.getCategoria().getIdCategoria();
    }
}
