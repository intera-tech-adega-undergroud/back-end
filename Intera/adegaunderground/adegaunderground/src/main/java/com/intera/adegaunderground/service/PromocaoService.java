package com.intera.adegaunderground.service;

import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.PrecoPromocionalDTO;
import com.intera.adegaunderground.dto.PromocaoDTO;
import com.intera.adegaunderground.dto.PromocaoRequestDTO;
import com.intera.adegaunderground.entity.AlvoPromocao;
import com.intera.adegaunderground.entity.Categoria;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.Promocao;
import com.intera.adegaunderground.repository.CategoriaRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.repository.PromocaoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Promoções (item 16, D-Q = 1): cadastro, ativação, listagem e preços promocionais de agora para o PDV.
 * O cálculo do preço é o do {@link PromocaoAplicador}, o mesmo da venda.
 */
@Service
public class PromocaoService {

    private static final Logger logger = LoggerFactory.getLogger(PromocaoService.class);

    private final PromocaoRepository promocaoRepository;
    private final ProdutoRepository produtoRepository;
    private final CategoriaRepository categoriaRepository;
    private final FuncionarioRepository funcionarioRepository;
    private final BeneficiosPromocao beneficios;
    private final PromocaoAplicador aplicador;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public PromocaoService(PromocaoRepository promocaoRepository, ProdutoRepository produtoRepository,
                           CategoriaRepository categoriaRepository, FuncionarioRepository funcionarioRepository,
                           BeneficiosPromocao beneficios, PromocaoAplicador aplicador) {
        this(promocaoRepository, produtoRepository, categoriaRepository, funcionarioRepository, beneficios, aplicador,
                Clock.systemDefaultZone());
    }

    PromocaoService(PromocaoRepository promocaoRepository, ProdutoRepository produtoRepository,
                    CategoriaRepository categoriaRepository, FuncionarioRepository funcionarioRepository,
                    BeneficiosPromocao beneficios, PromocaoAplicador aplicador, Clock clock) {
        this.promocaoRepository = promocaoRepository;
        this.produtoRepository = produtoRepository;
        this.categoriaRepository = categoriaRepository;
        this.funcionarioRepository = funcionarioRepository;
        this.beneficios = beneficios;
        this.aplicador = aplicador;
        this.clock = clock;
    }

    @Transactional
    public PromocaoDTO criar(PromocaoRequestDTO dto) {
        Promocao p = new Promocao();
        preencher(p, dto);
        p.setAtivo(true);
        p.setCriador(usuarioLogado());
        p.setCriadoEm(agora());
        p = promocaoRepository.save(p);
        logger.info("promocao_criada idPromocao={} alvo={} tipo={} valor={} idFuncionario={}", p.getIdPromocao(),
                p.getAlvo(), p.getTipoBeneficio(), p.getValor(), p.getCriador().getIdFuncionario());
        return PromocaoDTO.de(p, agora());
    }

    /** Substitui os dados (não muda ativo, criador nem criado_em). Vendas já feitas guardam os valores cobrados. */
    @Transactional
    public PromocaoDTO atualizar(Integer id, PromocaoRequestDTO dto) {
        Promocao p = buscar(id);
        preencher(p, dto);
        p = promocaoRepository.save(p);
        logger.info("promocao_atualizada idPromocao={} idFuncionario={}", id, usuarioLogado().getIdFuncionario());
        return PromocaoDTO.de(p, agora());
    }

    @Transactional
    public PromocaoDTO alterarAtivo(Integer id, boolean ativo) {
        Promocao p = buscar(id);
        if (ativo) {
            exigirProdutoAtivo(p);
        }
        p.setAtivo(ativo);
        p = promocaoRepository.save(p);
        logger.info("promocao_ativo idPromocao={} ativo={} idFuncionario={}", id, ativo,
                usuarioLogado().getIdFuncionario());
        return PromocaoDTO.de(p, agora());
    }

    @Transactional(readOnly = true)
    public PromocaoDTO detalhar(Integer id) {
        return PromocaoDTO.de(buscar(id), agora());
    }

    @Transactional(readOnly = true)
    public List<PromocaoDTO> listar(Boolean vigentes, Integer idProduto, Integer idCategoria) {
        LocalDateTime agora = agora();
        return promocaoRepository.listar(Boolean.TRUE.equals(vigentes), agora, idProduto, idCategoria).stream()
                .map(p -> PromocaoDTO.de(p, agora))
                .toList();
    }

    /**
     * Preço promocional de agora de cada produto ativo com promoção vigente (para o PDV), em ordem de nome.
     * {@code idProduto} opcional restringe a um produto (lista vazia se ele não tem promoção).
     */
    @Transactional(readOnly = true)
    public List<PrecoPromocionalDTO> vigentes(Integer idProduto) {
        LocalDateTime agora = agora();
        List<Promocao> promocoes = promocaoRepository.vigentes(agora);
        if (promocoes.isEmpty()) {
            return List.of();
        }
        Set<Integer> ids = promocoes.stream().filter(p -> p.getAlvo() == AlvoPromocao.PRODUTO)
                .map(p -> p.getProduto().getIdProduto()).collect(Collectors.toSet());
        Set<Integer> categorias = promocoes.stream().filter(p -> p.getAlvo() == AlvoPromocao.CATEGORIA)
                .map(p -> p.getCategoria().getIdCategoria()).collect(Collectors.toSet());
        List<Produto> produtos = produtoRepository.alvosDePromocao(ids.isEmpty() ? Set.of(-1) : ids,
                        categorias.isEmpty() ? Set.of(-1) : categorias).stream()
                .filter(p -> idProduto == null || idProduto.equals(p.getIdProduto()))
                .toList();
        Map<Integer, PromocaoAplicador.PrecoItem> precos = aplicador.calcular(produtos, promocoes, agora);
        return produtos.stream()
                .filter(p -> precos.containsKey(p.getIdProduto()))
                .sorted(Comparator.comparing(Produto::getNome, Comparator.nullsLast(String::compareToIgnoreCase))
                        .thenComparing(Produto::getIdProduto))
                .map(p -> {
                    PromocaoAplicador.PrecoItem i = precos.get(p.getIdProduto());
                    Promocao promo = i.promocao();
                    return new PrecoPromocionalDTO(p.getIdProduto(), p.getNome(), i.precoCheio(),
                            i.descontoPorUnidade(), i.precoUnitario(), promo.getIdPromocao(), promo.getNome(),
                            promo.getAlvo().name(), promo.getTipoBeneficio(), promo.getValor(), promo.getFimVigencia());
                })
                .toList();
    }

    private void preencher(Promocao p, PromocaoRequestDTO dto) {
        String nome = dto.nome() == null ? "" : dto.nome().trim();
        if (nome.isEmpty()) {
            throw new IllegalArgumentException("Informe o nome da promoção.");
        }
        AlvoPromocao alvo;
        try {
            alvo = AlvoPromocao.valueOf(dto.alvo().trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Alvo inválido: " + dto.alvo() + ". Use PRODUTO ou CATEGORIA.");
        }
        BeneficioPromocao beneficio = beneficios.de(dto.tipoBeneficio());
        beneficio.validarValor(dto.valor());
        if (!dto.fimVigencia().isAfter(dto.inicioVigencia())) {
            throw new IllegalArgumentException("O fim da vigência precisa ser depois do início.");
        }
        if (alvo == AlvoPromocao.PRODUTO) {
            if (dto.idProduto() == null || dto.idCategoria() != null) {
                throw new IllegalArgumentException("Promoção de PRODUTO exige idProduto e não aceita idCategoria.");
            }
            Produto produto = produtoRepository.findById(dto.idProduto())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado"));
            p.setProduto(produto);
            p.setCategoria(null);
        } else {
            if (dto.idCategoria() == null || dto.idProduto() != null) {
                throw new IllegalArgumentException("Promoção de CATEGORIA exige idCategoria e não aceita idProduto.");
            }
            Categoria categoria = categoriaRepository.findByIdCategoria(dto.idCategoria())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Categoria não encontrada"));
            p.setCategoria(categoria);
            p.setProduto(null);
        }
        p.setNome(nome);
        p.setAlvo(alvo);
        p.setTipoBeneficio(beneficio.tipo());
        p.setValor(dto.valor());
        p.setInicioVigencia(dto.inicioVigencia());
        p.setFimVigencia(dto.fimVigencia());
        if (p.getIdPromocao() == null || Boolean.TRUE.equals(p.getAtivo())) {
            exigirProdutoAtivo(p);
        }
    }

    /** Promoção de produto excluído logicamente não pode ser criada nem ficar ativa (409). */
    private static void exigirProdutoAtivo(Promocao p) {
        if (p.getAlvo() == AlvoPromocao.PRODUTO && p.getProduto() != null
                && Boolean.FALSE.equals(p.getProduto().getAtivo())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "O produto " + p.getProduto().getIdProduto() + " está inativo; a promoção não pode ficar ativa.");
        }
    }

    private Promocao buscar(Integer id) {
        return promocaoRepository.buscar(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Promoção não encontrada"));
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .filter(Objects::nonNull)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }

    private LocalDateTime agora() {
        return LocalDateTime.now(clock);
    }
}
