package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.EntradaEstoqueDTO;
import com.intera.adegaunderground.dto.MovimentoEstoqueDTO;
import com.intera.adegaunderground.dto.MovimentoEstoqueRequestDTO;
import com.intera.adegaunderground.dto.ProdutoRequestDTO;
import com.intera.adegaunderground.entity.Categoria;
import com.intera.adegaunderground.entity.CategoriaBebida;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.CategoriaRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.StockProductDTO;
import com.intera.adegaunderground.dto.HistoricoPrecoDTO;
import com.intera.adegaunderground.service.CursorPaginationService;
import com.intera.adegaunderground.service.EstoqueService;
import com.intera.adegaunderground.service.HistoricoPrecoService;
import org.springframework.format.annotation.DateTimeFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/produtos")
public class ProdutoController {

    @Autowired
    private ProdutoRepository produtoRepository;

    @Autowired
    private CategoriaRepository categoriaRepository;

    @Autowired
    private FuncionarioRepository funcionarioRepository;

    @Autowired
    private CursorPaginationService pagination;

    @Autowired
    private HistoricoPrecoService historicoPrecoService;

    @Autowired
    private EstoqueService estoqueService;

    /** Por padrão oculta os excluídos (D-N); incluirInativos=true é para as telas de cadastro. */
    @GetMapping
    public ResponseEntity<List<Produto>> listarProdutos(@RequestParam(defaultValue = "false") boolean incluirInativos) {
        return ResponseEntity.ok(produtoRepository.listar(incluirInativos));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> listaPorId(@PathVariable Integer id) {
        return produtoRepository.findById(id)
                .map(produto -> ResponseEntity.ok(produto))
                .orElse(ResponseEntity.notFound().build());
    }

    /** Nome exato; oculta excluídos salvo incluirInativos=true (aí o ativo tem preferência sobre o excluído). */
    @GetMapping("/nome/{nome}")
    public ResponseEntity<?> listaPorNome(@PathVariable String nome,
                                          @RequestParam(defaultValue = "false") boolean incluirInativos) {
        return produtoRepository.buscarPorNome(nome, incluirInativos).stream().findFirst()
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/paginados")
    public ResponseEntity<CursorPage<StockProductDTO>> listStockPage(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "5") int limit,
            @RequestParam(defaultValue = "") String busca,
            @RequestParam(defaultValue = "false") boolean incluirInativos
    ) {
        return ResponseEntity.ok(
                pagination.findStock(cursor, limit, busca, incluirInativos)
        );
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> atualizar(@PathVariable Integer id, @Valid @RequestBody ProdutoRequestDTO produto) {

        return produtoRepository.findById(id)
                .map(produtoExistente -> {
                    Categoria categoria = findCategory(produto);
                    Produto garrafaOrigem = resolverGarrafaOrigem(produto, id);
                    String imagem = produto.imagem() == null ? null : validarImagem(produto.imagem());
                    aplicarAtivo(produtoExistente, produto.ativo());
                    // Só a dose recebe o vínculo pela API; nas demais categorias o vínculo atual é mantido.
                    if (garrafaOrigem != null) {
                        produtoExistente.setProdutoPai(garrafaOrigem);
                    }
                    produtoExistente.setNome(produto.nome());
                    if (produtoExistente.getPreco() == null
                            || produtoExistente.getPreco().compareTo(produto.preco()) != 0) {
                        if (!UsuarioLogado.temPermissao(PermissaoCodigo.PRODUTOS_PRECO)) {
                            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para alterar preços");
                        }
                        produtoExistente.setPrecoAlteradoPor(funcionarioLogadoId());
                    }
                    produtoExistente.setPreco(produto.preco());
                    produtoExistente.setQtdMinimo(produto.qtdMinima());
                    produtoExistente.setVolumeMl(produto.volumeMl());
                    produtoExistente.setEmbalagem(produto.embalagem());
                    produtoExistente.setCategoria(categoria);
                    if (produto.imagem() != null) {
                        produtoExistente.setImagem(imagem);
                    }
                    // Ausente = mantém; null explícito = limpa; número = grava.
                    if (produto.custoUnitario() != null) {
                        produtoExistente.setCustoUnitario(produto.custoUnitario().valor());
                    }

                    Produto atualizado = produtoRepository.save(produtoExistente);
                    return ResponseEntity.ok(atualizado);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<?> cadastrar(@Valid @RequestBody ProdutoRequestDTO produto) {

        Categoria categoria = findCategory(produto);
        Produto garrafaOrigem = resolverGarrafaOrigem(produto, null);
        String imagem = produto.imagem() == null ? null : validarImagem(produto.imagem());

        Produto novoProduto = new Produto();
        novoProduto.setProdutoPai(garrafaOrigem);

        novoProduto.setAtivo(true);
        novoProduto.setEmbalagem(produto.embalagem());
        novoProduto.setCategoria(categoria);
        novoProduto.setPreco(produto.preco());
        novoProduto.setNome(produto.nome());
        novoProduto.setQtdUnidade(produto.qtdUnidade());
        novoProduto.setQtdMinimo(produto.qtdMinima());
        novoProduto.setVolumeMl(produto.volumeMl());
        novoProduto.setImagem(imagem);
        novoProduto.setCustoUnitario(produto.custoUnitario() == null ? null : produto.custoUnitario().valor());

        // D-R: quantidade inicial > 0 vira ENTRADA "Saldo inicial" no livro, na mesma transação.
        Produto novoProdutoResposta = estoqueService.cadastrar(novoProduto);
        return ResponseEntity.status(201).body(novoProdutoResposta);
    }

    /**
     * Histórico de preços do produto (permissão produtos_preco). Datas AAAA-MM-DD, as duas ou nenhuma
     * (padrão: últimos 90 dias); do mais recente para o mais antigo.
     */
    @GetMapping("/{id}/historico-preco")
    public ResponseEntity<List<HistoricoPrecoDTO>> historicoPreco(
            @PathVariable Integer id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim) {
        return ResponseEntity.ok(historicoPrecoService.listar(id, dataInicio, dataFim));
    }

    /**
     * Exclusão lógica (D-K): o produto fica com ativo=false. Não apaga a linha, então o histórico de preços
     * (FK com ON DELETE CASCADE) e as vendas que o citam ficam intactos. Repetir o DELETE também devolve 204.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deletar(@PathVariable Integer id) {
        return produtoRepository.findById(id)
                .map(produto -> {
                    if (!Boolean.FALSE.equals(produto.getAtivo())) {
                        produto.setAtivo(false);
                        produtoRepository.save(produto);
                    }
                    return ResponseEntity.noContent().build();
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * Entrada de estoque (D-R): trava o produto, soma a quantidade e grava ENTRADA em movimento_estoque com o
     * usuário logado, saldo antes/depois e o motivo opcional. Resposta: o produto atualizado (como antes).
     */
    @PatchMapping("/{id}/entrada")
    public ResponseEntity<Produto> entradaEstoque(
            @PathVariable Integer id,
            @RequestBody @Valid EntradaEstoqueDTO entrada) {
        return ResponseEntity.ok(estoqueService.registrarEntrada(id, entrada.getQuantidade(), entrada.getMotivo()));
    }

    /**
     * Perda, amostra ou ajuste de unidades (D-R). PERDA/AMOSTRA pedem estoque_perdas; AJUSTE, estoque_ajuste.
     * Resposta 201 com o movimento gravado (mesmo formato de GET /estoque/movimentos).
     */
    @PostMapping("/{id}/movimentos")
    public ResponseEntity<MovimentoEstoqueDTO> registrarMovimento(
            @PathVariable Integer id,
            @RequestBody @Valid MovimentoEstoqueRequestDTO movimento) {
        return ResponseEntity.status(201).body(estoqueService.registrarMovimento(id, movimento));
    }

    private Categoria findCategory(ProdutoRequestDTO produto) {
        Categoria categoria = categoriaRepository.findByCategoria(produto.categoria());
        if (categoria == null) {
            throw new IllegalArgumentException("Categoria não cadastrada. Consulte GET /categorias.");
        }
        // volumeMl é opcional só em DRINK (o drink é definido pela composição); na dose precisa ser > 0.
        if (produto.volumeMl() == null && produto.categoria() != CategoriaBebida.DRINK) {
            throw new IllegalArgumentException("Informe o volume (volumeMl, em ml; use 0 quando não se aplica).");
        }
        if (produto.categoria() == CategoriaBebida.BEBIDA_FRACIONADA && produto.volumeMl() <= 0) {
            throw new IllegalArgumentException("Dose (BEBIDA_FRACIONADA) precisa de volume (volumeMl) maior que zero.");
        }
        return categoria;
    }

    /**
     * Garrafa de origem da dose (Produto.produtoPai). BEBIDA_FRACIONADA exige idProdutoPai de uma garrafa
     * existente, ativa, BEBIDA_UNIDADE, com volume > 0 e não menor que a dose. Nas outras categorias o campo é
     * recusado (null = nada a aplicar). Roda antes de qualquer alteração no produto. {@code idProprio}: id no PUT.
     */
    private Produto resolverGarrafaOrigem(ProdutoRequestDTO produto, Integer idProprio) {
        Integer idPai = produto.idProdutoPai();
        if (produto.categoria() != CategoriaBebida.BEBIDA_FRACIONADA) {
            if (idPai != null) {
                throw new IllegalArgumentException(
                        "Garrafa de origem (idProdutoPai) só pode ser informada para BEBIDA_FRACIONADA.");
            }
            return null;
        }
        if (idPai == null) {
            throw new IllegalArgumentException(
                    "Dose (BEBIDA_FRACIONADA) precisa da garrafa de origem: informe idProdutoPai.");
        }
        if (idPai.equals(idProprio)) {
            throw new IllegalArgumentException("A dose não pode ser a sua própria garrafa de origem.");
        }
        Produto garrafa = produtoRepository.findById(idPai)
                .orElseThrow(() -> new IllegalArgumentException("Garrafa de origem não encontrada: " + idPai + "."));
        if (Boolean.FALSE.equals(garrafa.getAtivo())) {
            throw new IllegalArgumentException(
                    "Garrafa de origem está excluída (inativa): " + garrafa.getNome() + ". Reative-a ou escolha outra.");
        }
        if (garrafa.getCategoria() == null
                || garrafa.getCategoria().getCategoria() != CategoriaBebida.BEBIDA_UNIDADE) {
            throw new IllegalArgumentException(
                    "Garrafa de origem precisa ser da categoria BEBIDA_UNIDADE: " + garrafa.getNome() + ".");
        }
        if (garrafa.getVolumeMl() == null || garrafa.getVolumeMl() <= 0) {
            throw new IllegalArgumentException(
                    "Garrafa de origem precisa ter volume (volumeMl) maior que zero: " + garrafa.getNome() + ".");
        }
        if (produto.volumeMl() > garrafa.getVolumeMl()) {
            throw new IllegalArgumentException("Volume da dose (" + produto.volumeMl()
                    + " ml) não pode ser maior que o volume da garrafa de origem (" + garrafa.getVolumeMl() + " ml).");
        }
        return garrafa;
    }

    /**
     * D-N: true reativa (a rota PUT já exige produtos_criar); false exclui, o que pede produtos_excluir como o
     * DELETE. Ausente ou igual ao atual, nada muda.
     */
    private void aplicarAtivo(Produto produto, Boolean ativo) {
        boolean ativoAtual = !Boolean.FALSE.equals(produto.getAtivo());
        if (ativo == null || ativo == ativoAtual) {
            return;
        }
        if (!ativo && !UsuarioLogado.temPermissao(PermissaoCodigo.PRODUTOS_EXCLUIR)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você não tem permissão para excluir produtos");
        }
        produto.setAtivo(ativo);
    }

    /**
     * D-O: imagem é uma URL absoluta http/https (até 255, o tamanho de tbl_produto.imagem; o @Size do DTO barra
     * antes). Vazia ou só espaços = sem imagem (null). Qualquer outra coisa = 400.
     */
    static String validarImagem(String imagem) {
        String valor = imagem.trim();
        if (valor.isEmpty()) {
            return null;
        }
        String erro = "Imagem inválida: informe uma URL http ou https (até 255 caracteres) ou deixe vazio.";
        if (valor.length() > 255) {
            throw new IllegalArgumentException(erro);
        }
        URI uri;
        try {
            uri = new URI(valor);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(erro);
        }
        String esquema = uri.getScheme();
        if (esquema == null
                || !(esquema.equalsIgnoreCase("http") || esquema.equalsIgnoreCase("https"))
                || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException(erro);
        }
        return valor;
    }

    /** Id do funcionário autenticado (o JWT guarda o e-mail), ou null se não houver. */
    private Integer funcionarioLogadoId() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null) {
            return null;
        }
        return funcionarioRepository.findByEmail(auth.getName())
                .map(Funcionario::getIdFuncionario)
                .orElse(null);
    }
}
