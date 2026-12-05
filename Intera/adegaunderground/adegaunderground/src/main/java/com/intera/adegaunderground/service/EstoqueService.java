package com.intera.adegaunderground.service;

import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.MovimentoEstoqueDTO;
import com.intera.adegaunderground.dto.MovimentoEstoqueRequestDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.MovimentoEstoque;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import com.intera.adegaunderground.entity.TipoMovimentoManual;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.pagination.CursorCodec;
import com.intera.adegaunderground.repository.CursorQueryRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Estoque em unidades fora da venda (D-R e D-S): entrada, saldo inicial do cadastro, perda, amostra e ajuste,
 * todos no livro movimento_estoque com o usuário logado e saldo antes/depois, e a consulta paginada do livro.
 * Cada escrita trava o produto (SELECT ... FOR UPDATE), como a venda, para não perder atualização concorrente.
 */
@Service
public class EstoqueService {

    public static final String MOTIVO_SALDO_INICIAL = "Saldo inicial";

    private final ProdutoRepository produtoRepository;
    private final MovimentacaoEstoqueService movimentacaoEstoqueService;
    private final FuncionarioRepository funcionarioRepository;
    private final EstoqueNotifier estoqueNotifier;
    private final CursorQueryRepository cursorQueryRepository;

    public EstoqueService(ProdutoRepository produtoRepository,
                          MovimentacaoEstoqueService movimentacaoEstoqueService,
                          FuncionarioRepository funcionarioRepository,
                          EstoqueNotifier estoqueNotifier,
                          CursorQueryRepository cursorQueryRepository) {
        this.produtoRepository = produtoRepository;
        this.movimentacaoEstoqueService = movimentacaoEstoqueService;
        this.funcionarioRepository = funcionarioRepository;
        this.estoqueNotifier = estoqueNotifier;
        this.cursorQueryRepository = cursorQueryRepository;
    }

    /**
     * POST /produtos: grava o produto e, se a quantidade inicial for maior que zero, uma ENTRADA de 0 para a
     * quantidade com motivo "Saldo inicial". Tudo na mesma transação.
     */
    @Transactional
    public Produto cadastrar(Produto novo) {
        Produto salvo = produtoRepository.save(novo);
        Integer quantidade = salvo.getQtdUnidade();
        if (quantidade != null && quantidade > 0) {
            movimentacaoEstoqueService.registrarEstoque(salvo, TipoMovimentoEstoque.ENTRADA, quantidade, 0,
                    null, usuarioLogado().getIdFuncionario(), MOTIVO_SALDO_INICIAL);
        }
        return salvo;
    }

    /** PATCH /produtos/{id}/entrada: soma a quantidade com o produto travado e grava a ENTRADA. */
    @Transactional
    public Produto registrarEntrada(Integer idProduto, int quantidade, String motivo) {
        Produto produto = travar(idProduto);
        int saldoAnterior = saldo(produto);
        Funcionario ator = usuarioLogado();

        produto.setQtdUnidade(Math.addExact(saldoAnterior, quantidade));
        Produto salvo = produtoRepository.save(produto);
        movimentacaoEstoqueService.registrarEstoque(salvo, TipoMovimentoEstoque.ENTRADA, quantidade,
                saldoAnterior, null, ator.getIdFuncionario(), textoOuNulo(motivo));
        return salvo;
    }

    /**
     * POST /produtos/{id}/movimentos. PERDA/AMOSTRA (estoque_perdas): quantidade > 0, sai do estoque e não pode
     * passar do saldo (409; estoque negativo só pela venda). AJUSTE (estoque_ajuste): delta com sinal, diferente
     * de zero; o ajuste negativo também não pode deixar o saldo abaixo de zero. Motivo obrigatório.
     */
    @Transactional
    public MovimentoEstoqueDTO registrarMovimento(Integer idProduto, MovimentoEstoqueRequestDTO dto) {
        TipoMovimentoManual tipo = dto.tipo();
        if (!UsuarioLogado.temPermissao(tipo.permissao())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Você não tem permissão para registrar " + tipo.name() + " (" + tipo.permissao() + ").");
        }
        int quantidade = dto.quantidade();
        if (tipo.saida() && quantidade <= 0) {
            throw new IllegalArgumentException("A quantidade de " + tipo.name() + " deve ser maior que zero.");
        }
        if (!tipo.saida() && quantidade == 0) {
            throw new IllegalArgumentException("O ajuste deve ter quantidade diferente de zero "
                    + "(positiva soma, negativa subtrai).");
        }
        String motivo = textoOuNulo(dto.motivo());
        if (motivo == null) {
            throw new IllegalArgumentException("Informe o motivo.");
        }
        int delta = tipo.saida() ? Math.negateExact(quantidade) : quantidade;

        Produto produto = travar(idProduto);
        int saldoAnterior = saldo(produto);
        int saldoPosterior = Math.addExact(saldoAnterior, delta);
        if (delta < 0 && saldoPosterior < 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A saída de " + Math.negateExact(delta) + " unidade(s) é maior que o saldo do produto ("
                            + saldoAnterior + "). Estoque negativo só é permitido na venda.");
        }
        Funcionario ator = usuarioLogado();

        produto.setQtdUnidade(saldoPosterior);
        produtoRepository.save(produto);
        MovimentoEstoque m = movimentacaoEstoqueService.registrarEstoque(produto, tipo.movimento(), delta,
                saldoAnterior, null, ator.getIdFuncionario(), motivo);
        if (delta < 0 && produto.getQtdMinimo() != null && saldoPosterior <= produto.getQtdMinimo()) {
            estoqueNotifier.notificarObservers(produto);
        }
        return MovimentoEstoqueDTO.de(m, produto.getNome(), ator.getNomeUsuario());
    }

    /**
     * GET /estoque/movimentos (D-S): do mais recente para o mais antigo, cursor por id. Datas AAAA-MM-DD, cada
     * uma opcional; o período é [dataInicio 00:00, dataFim + 1 dia 00:00).
     */
    @Transactional(readOnly = true)
    public CursorPage<MovimentoEstoqueDTO> listarMovimentos(String cursor, int limit, Integer idProduto, String tipo,
                                                           LocalDate dataInicio, LocalDate dataFim,
                                                           Integer idFuncionario) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("O limite deve estar entre 1 e 100.");
        }
        if (idProduto != null && idProduto < 1) {
            throw new IllegalArgumentException("O produto deve ser maior que zero.");
        }
        if (idFuncionario != null && idFuncionario < 1) {
            throw new IllegalArgumentException("O funcionário deve ser maior que zero.");
        }
        if (dataInicio != null && dataFim != null && dataInicio.isAfter(dataFim)) {
            throw new IllegalArgumentException("A data inicial não pode ser depois da data final.");
        }
        if (LocalDate.MAX.equals(dataFim)) {
            throw new IllegalArgumentException("Data final fora do intervalo permitido.");
        }
        TipoMovimentoEstoque tipoMovimento = tipo == null || tipo.isBlank() ? null : tipoMovimento(tipo);

        String scope = CursorCodec.scope("stock-movements|" + idProduto + "|" + tipoMovimento + "|" + dataInicio
                + "|" + dataFim + "|" + idFuncionario);
        int before = CursorCodec.decode(cursor, scope);
        List<MovimentoEstoqueDTO> rows = cursorQueryRepository.findStockMovementsBefore(before, limit, idProduto,
                        tipoMovimento,
                        dataInicio == null ? null : dataInicio.atStartOfDay(),
                        dataFim == null ? null : dataFim.plusDays(1).atStartOfDay(),
                        idFuncionario)
                .stream()
                .map(MovimentoEstoqueDTO::de)
                .toList();
        return CursorPage.from(rows, limit, scope, MovimentoEstoqueDTO::id);
    }

    private static TipoMovimentoEstoque tipoMovimento(String tipo) {
        try {
            return TipoMovimentoEstoque.valueOf(tipo.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Tipo inválido. Use um de: "
                    + Arrays.toString(TipoMovimentoEstoque.values()) + ".");
        }
    }

    private Produto travar(Integer idProduto) {
        return produtoRepository.findParaMovimentar(idProduto)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado."));
    }

    private static int saldo(Produto produto) {
        if (produto.getQtdUnidade() == null) {
            throw new IllegalArgumentException("Produto sem quantidade de estoque cadastrada.");
        }
        return produto.getQtdUnidade();
    }

    private static String textoOuNulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }
}
