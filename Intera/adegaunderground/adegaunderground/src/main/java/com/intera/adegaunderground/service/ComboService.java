package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.ComboDTO;
import com.intera.adegaunderground.dto.ComboLinhaDTO;
import com.intera.adegaunderground.dto.ComponentesComboRequestDTO;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Combo;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.repository.ComboRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Composição de COMBO e DRINK (D-P; tbl_combo, rota /combos): leitura enxuta e substituição validada da lista de
 * componentes. Linha em unidades ({@code quantidade} > 0) ou, só em DRINK, linha em ml ({@code quantidadeMl} > 0
 * de uma garrafa BEBIDA_UNIDADE com volume; {@code quantidade} = 1).
 */
@Service
public class ComboService {

    private final ComboRepository comboRepository;
    private final ProdutoRepository produtoRepository;

    public ComboService(ComboRepository comboRepository, ProdutoRepository produtoRepository) {
        this.comboRepository = comboRepository;
        this.produtoRepository = produtoRepository;
    }

    /** GET /combos: uma linha por componente, nos nomes de antes. */
    @Transactional(readOnly = true)
    public List<ComboLinhaDTO> listar() {
        return comboRepository.listar().stream().map(ComboLinhaDTO::de).toList();
    }

    /** GET /combos/{id}: 404 se o produto não existe; 400 se não é da categoria COMBO nem DRINK. */
    @Transactional(readOnly = true)
    public ComboDTO buscar(Integer idCombo) {
        Produto combo = produtoRepository.findById(idCombo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Combo ou drink não encontrado."));
        exigirDonoDeComposicao(combo);
        return dto(combo, comboRepository.componentes(idCombo));
    }

    /**
     * PUT /combos/{id}/componentes: troca a composição inteira do COMBO ou DRINK. Trava o dono (duas edições ao
     * mesmo tempo não se misturam) e valida tudo antes de apagar a composição atual: componente existe, não é o
     * próprio dono nem um COMBO ou DRINK, está ativo, não se repete e tem quantidade > 0 ou, só em DRINK,
     * quantidadeMl > 0 de uma garrafa BEBIDA_UNIDADE com volumeMl > 0.
     */
    @Transactional
    public ComboDTO substituirComponentes(Integer idCombo, ComponentesComboRequestDTO dto) {
        Produto combo = produtoRepository.findParaMovimentar(idCombo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Combo ou drink não encontrado."));
        exigirDonoDeComposicao(combo);
        boolean drink = categoria(combo) == CategoriaBebida.DRINK;
        String dono = drink ? "drink" : "combo";

        Set<Integer> vistos = new HashSet<>();
        List<Combo> novos = new ArrayList<>();
        for (ComponentesComboRequestDTO.Item item : dto.componentes()) {
            Integer id = item.idProduto();
            if (!vistos.add(id)) {
                throw new IllegalArgumentException("O componente id " + id
                        + " aparece mais de uma vez; informe cada produto uma vez, com a quantidade total.");
            }
            if (id.equals(idCombo)) {
                throw new IllegalArgumentException("O " + dono + " não pode ser componente dele mesmo.");
            }
            Produto componente = produtoRepository.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("Componente id " + id + " não encontrado."));
            CategoriaBebida tipo = categoria(componente);
            if (tipo == CategoriaBebida.COMBO || tipo == CategoriaBebida.DRINK) {
                throw new IllegalArgumentException("O componente \"" + componente.getNome() + "\" (id " + id
                        + ") é um " + (tipo == CategoriaBebida.COMBO ? "combo" : "drink")
                        + "; combo ou drink não pode ser componente de " + dono + ".");
            }
            if (Boolean.FALSE.equals(componente.getAtivo())) {
                throw new IllegalArgumentException("O componente \"" + componente.getNome() + "\" (id " + id
                        + ") está excluído. Reative-o no cadastro antes de usá-lo no " + dono + ".");
            }
            Combo linha = new Combo();
            linha.setProdutoPai(combo);
            linha.setProdutoFilho(componente);
            if (item.quantidadeMl() != null) {
                validarLinhaEmMl(drink, componente, item.quantidadeMl());
                linha.setQuantidade(1);
                linha.setQuantidadeMl(item.quantidadeMl());
            } else {
                if (item.quantidade() == null || item.quantidade() <= 0) {
                    throw new IllegalArgumentException("Informe a quantidade (maior que zero) do componente \""
                            + componente.getNome() + "\" (id " + id + ").");
                }
                linha.setQuantidade(item.quantidade());
            }
            novos.add(linha);
        }

        comboRepository.apagarComponentes(idCombo);
        comboRepository.saveAll(novos);
        novos.sort(Comparator.comparing(c -> c.getProdutoFilho().getIdProduto()));
        return dto(combo, novos);
    }

    /** Linha em ml: só em DRINK, valor > 0, componente BEBIDA_UNIDADE (já checado ativo) com volumeMl > 0. */
    private static void validarLinhaEmMl(boolean drink, Produto componente, Integer quantidadeMl) {
        String nome = "\"" + componente.getNome() + "\" (id " + componente.getIdProduto() + ")";
        if (!drink) {
            throw new IllegalArgumentException("quantidadeMl só pode ser informada na composição de DRINK; "
                    + "no combo, informe a quantidade em unidades de " + nome + ".");
        }
        if (quantidadeMl <= 0) {
            throw new IllegalArgumentException("quantidadeMl de " + nome + " deve ser maior que zero.");
        }
        if (categoria(componente) != CategoriaBebida.BEBIDA_UNIDADE) {
            throw new IllegalArgumentException("Ingrediente em ml precisa ser uma garrafa (BEBIDA_UNIDADE): " + nome
                    + " não é. Para outros itens, informe a quantidade em unidades.");
        }
        if (componente.getVolumeMl() == null || componente.getVolumeMl() <= 0) {
            throw new IllegalArgumentException("A garrafa " + nome
                    + " não tem volume (volumeMl) cadastrado; cadastre o volume antes de usá-la em ml.");
        }
    }

    private static void exigirDonoDeComposicao(Produto produto) {
        CategoriaBebida tipo = categoria(produto);
        if (tipo != CategoriaBebida.COMBO && tipo != CategoriaBebida.DRINK) {
            throw new IllegalArgumentException("O produto id " + produto.getIdProduto()
                    + " não é da categoria COMBO nem DRINK.");
        }
    }

    private static CategoriaBebida categoria(Produto produto) {
        return produto.getCategoria() == null ? null : produto.getCategoria().getCategoria();
    }

    private static ComboDTO dto(Produto combo, List<Combo> linhas) {
        List<ComboDTO.ComponenteComboDTO> componentes = linhas.stream()
                .map(c -> {
                    Produto f = c.getProdutoFilho();
                    return new ComboDTO.ComponenteComboDTO(f.getIdProduto(), f.getNome(),
                            f.getCategoria() == null || f.getCategoria().getCategoria() == null
                                    ? null : f.getCategoria().getCategoria().name(),
                            f.getAtivo(), c.getQuantidade(), c.getQuantidadeMl());
                })
                .toList();
        return new ComboDTO(combo.getIdProduto(), combo.getNome(), combo.getPreco(), combo.getAtivo(), componentes);
    }
}
