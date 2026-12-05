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

/** Composição dos combos (D-P): leitura enxuta e substituição validada da lista de componentes. */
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

    /** GET /combos/{id}: 404 se o produto não existe; 400 se não é da categoria COMBO. */
    @Transactional(readOnly = true)
    public ComboDTO buscar(Integer idCombo) {
        Produto combo = produtoRepository.findById(idCombo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Combo não encontrado."));
        exigirCombo(combo);
        return dto(combo, comboRepository.componentes(idCombo));
    }

    /**
     * PUT /combos/{id}/componentes: troca a composição inteira. Trava o produto combo (duas edições ao mesmo
     * tempo não se misturam) e valida tudo antes de apagar a composição atual: componente existe, não é o
     * próprio combo nem outro COMBO, está ativo, não se repete e tem quantidade > 0.
     */
    @Transactional
    public ComboDTO substituirComponentes(Integer idCombo, ComponentesComboRequestDTO dto) {
        Produto combo = produtoRepository.findParaMovimentar(idCombo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Combo não encontrado."));
        exigirCombo(combo);

        Set<Integer> vistos = new HashSet<>();
        List<Combo> novos = new ArrayList<>();
        for (ComponentesComboRequestDTO.Item item : dto.componentes()) {
            Integer id = item.idProduto();
            if (!vistos.add(id)) {
                throw new IllegalArgumentException("O componente id " + id
                        + " aparece mais de uma vez; informe cada produto uma vez, com a quantidade total.");
            }
            if (id.equals(idCombo)) {
                throw new IllegalArgumentException("O combo não pode ser componente dele mesmo.");
            }
            Produto componente = produtoRepository.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("Componente id " + id + " não encontrado."));
            if (ehCombo(componente)) {
                throw new IllegalArgumentException("O componente \"" + componente.getNome() + "\" (id " + id
                        + ") é um combo; combo dentro de combo não é permitido.");
            }
            if (Boolean.FALSE.equals(componente.getAtivo())) {
                throw new IllegalArgumentException("O componente \"" + componente.getNome() + "\" (id " + id
                        + ") está excluído. Reative-o no cadastro antes de usá-lo no combo.");
            }
            Combo linha = new Combo();
            linha.setProdutoPai(combo);
            linha.setProdutoFilho(componente);
            linha.setQuantidade(item.quantidade());
            novos.add(linha);
        }

        comboRepository.apagarComponentes(idCombo);
        comboRepository.saveAll(novos);
        novos.sort(Comparator.comparing(c -> c.getProdutoFilho().getIdProduto()));
        return dto(combo, novos);
    }

    private static void exigirCombo(Produto produto) {
        if (!ehCombo(produto)) {
            throw new IllegalArgumentException("O produto id " + produto.getIdProduto()
                    + " não é da categoria COMBO.");
        }
    }

    private static boolean ehCombo(Produto produto) {
        return produto.getCategoria() != null && produto.getCategoria().getCategoria() == CategoriaBebida.COMBO;
    }

    private static ComboDTO dto(Produto combo, List<Combo> linhas) {
        List<ComboDTO.ComponenteComboDTO> componentes = linhas.stream()
                .map(c -> {
                    Produto f = c.getProdutoFilho();
                    return new ComboDTO.ComponenteComboDTO(f.getIdProduto(), f.getNome(),
                            f.getCategoria() == null || f.getCategoria().getCategoria() == null
                                    ? null : f.getCategoria().getCategoria().name(),
                            f.getAtivo(), c.getQuantidade());
                })
                .toList();
        return new ComboDTO(combo.getIdProduto(), combo.getNome(), combo.getPreco(), combo.getAtivo(), componentes);
    }
}
