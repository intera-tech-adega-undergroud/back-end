package com.intera.adegaunderground.service;

import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.CancelarVendaDTO;
import com.intera.adegaunderground.entity.*;
import com.intera.adegaunderground.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Cancelamento de venda com devolução de estoque, de ml e de dinheiro.
 *
 * <p>Ponto de extensão: a devolução é descrita por um {@link PlanoDevolucao} (o que volta ao estoque,
 * o que volta às garrafas e quanto sai da gaveta) e aplicada por {@link #aplicar}. Hoje só existe o
 * plano TOTAL ({@link #planoTotal}), que marca a venda como CANCELADA. A devolução PARCIAL (schema em
 * análise) deve montar outro plano a partir dos itens escolhidos e reutilizar {@code aplicar}, sem
 * cancelar a venda.
 *
 * <p>Travas, na mesma ordem da venda para não haver deadlock: venda (exclusiva) → caixa da devolução
 * (exclusiva, como a sangria: o saldo da gaveta não pode mudar entre a conferência e a devolução) →
 * produtos em ordem crescente de id → garrafas em ordem crescente de id.
 */
@Service
public class CancelamentoVendaService {

    private static final Logger logger = LoggerFactory.getLogger(CancelamentoVendaService.class);

    private final EventoRepository eventoRepository;
    private final EventoPagamentoRepository eventoPagamentoRepository;
    private final MovimentoEstoqueRepository movimentoEstoqueRepository;
    private final MovimentoVolumeRepository movimentoVolumeRepository;
    private final ProdutoRepository produtoRepository;
    private final UnidadeBebidaRepository unidadeBebidaRepository;
    private final FuncionarioRepository funcionarioRepository;
    private final MovimentacaoEstoqueService movimentacaoEstoqueService;
    private final CaixaService caixaService;
    private final EntityManager entityManager;

    public CancelamentoVendaService(EventoRepository eventoRepository,
                                    EventoPagamentoRepository eventoPagamentoRepository,
                                    MovimentoEstoqueRepository movimentoEstoqueRepository,
                                    MovimentoVolumeRepository movimentoVolumeRepository,
                                    ProdutoRepository produtoRepository,
                                    UnidadeBebidaRepository unidadeBebidaRepository,
                                    FuncionarioRepository funcionarioRepository,
                                    MovimentacaoEstoqueService movimentacaoEstoqueService,
                                    CaixaService caixaService,
                                    EntityManager entityManager) {
        this.eventoRepository = eventoRepository;
        this.eventoPagamentoRepository = eventoPagamentoRepository;
        this.movimentoEstoqueRepository = movimentoEstoqueRepository;
        this.movimentoVolumeRepository = movimentoVolumeRepository;
        this.produtoRepository = produtoRepository;
        this.unidadeBebidaRepository = unidadeBebidaRepository;
        this.funcionarioRepository = funcionarioRepository;
        this.movimentacaoEstoqueService = movimentacaoEstoqueService;
        this.caixaService = caixaService;
        this.entityManager = entityManager;
    }

    /**
     * O que uma devolução desfaz. {@code estoque} e {@code volume} são as linhas dos livros gravadas pela
     * venda que serão revertidas; {@code dinheiro} é o valor que sai da gaveta como DEVOLUCAO_DINHEIRO.
     */
    record PlanoDevolucao(List<MovimentoEstoque> estoque, List<MovimentoVolume> volume, BigDecimal dinheiro) {
    }

    @Transactional
    public Evento cancelarTotal(Integer idEvento, CancelarVendaDTO dto) {
        // Trava exclusiva da venda PRIMEIRO: uma segunda devolução simultânea espera e vê CANCELADA.
        Evento venda = eventoRepository.findParaCancelar(idEvento)
                .filter(e -> e.getTipo() == TipoEvento.VENDA)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Venda não encontrada"));
        if (venda.getStatus() == StatusVenda.CANCELADA) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Esta venda já foi cancelada.");
        }
        // Caixa logo em seguida, ainda antes de qualquer leitura comum (o snapshot do MySQL ficaria fixo
        // e o saldo da gaveta não enxergaria sangrias e vendas confirmadas enquanto esperávamos a trava).
        Caixa caixa = dto.idCaixa() == null ? null : caixaService.travarParaDevolucao(dto.idCaixa());
        Funcionario ator = usuarioLogado();
        String motivo = dto.motivo().trim();

        aplicar(venda, planoTotal(venda), caixa, motivo, ator);

        venda.setStatus(StatusVenda.CANCELADA);
        venda.setCanceladoEm(LocalDateTime.now());
        venda.setMotivoCancelamento(motivo);
        venda.setFuncionarioCancelamento(ator);
        logger.info("venda_cancelada evento={} funcionario={}", idEvento, ator.getIdFuncionario());
        return eventoRepository.save(venda);
    }

    /** Plano TOTAL: devolve tudo o que a venda baixou e todo o dinheiro recebido nela. */
    PlanoDevolucao planoTotal(Evento venda) {
        Integer id = venda.getIdEvento();
        List<EventoPagamento> pagamentos = eventoPagamentoRepository.findDivisaoDaVenda(id);
        if (pagamentos.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Esta venda não tem os pagamentos registrados e não pode ser cancelada pelo sistema.");
        }
        // Pendente de decisão: o que fazer com o saldo devedor do cliente ao cancelar venda fiado.
        boolean temFiado = pagamentos.stream().anyMatch(p ->
                Boolean.TRUE.equals(p.getFormaPagamento().getGeraSaldoDevedor()) && p.getValorAplicado().signum() > 0);
        if (temFiado) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "O cancelamento de venda com parte em fiado ainda não está disponível.");
        }
        BigDecimal dinheiro = pagamentos.stream()
                .filter(p -> Boolean.TRUE.equals(p.getFormaPagamento().getEhDinheiro()))
                .map(EventoPagamento::getValorAplicado)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Só a baixa da venda volta. A abertura de garrafa não é desfeita: a garrafa continua aberta.
        List<MovimentoEstoque> estoque = movimentoEstoqueRepository.findByIdEventoOrderByIdAsc(id).stream()
                .filter(m -> m.getTipo() == TipoMovimentoEstoque.VENDA)
                .toList();
        List<MovimentoVolume> volume = movimentoVolumeRepository.findByIdEventoOrderByIdAsc(id).stream()
                .filter(m -> m.getTipo() == TipoMovimentoVolume.VENDA)
                .toList();
        if (estoque.isEmpty() && volume.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Esta venda é anterior ao registro de movimentações de estoque e não pode ser cancelada pelo sistema.");
        }
        return new PlanoDevolucao(estoque, volume, dinheiro);
    }

    /** Aplica um plano de devolução (total hoje; parcial no futuro). Não mexe no status da venda. */
    void aplicar(Evento venda, PlanoDevolucao plano, Caixa caixaDevolucao, String motivo, Funcionario ator) {
        Integer idEvento = venda.getIdEvento();
        Integer idAtor = ator.getIdFuncionario();

        if (plano.dinheiro().signum() > 0) {
            if (caixaDevolucao == null) {
                throw new IllegalArgumentException("Informe o caixa de onde sai a devolução em dinheiro.");
            }
            caixaService.registrarDevolucaoDinheiro(caixaDevolucao, idEvento, plano.dinheiro(), motivo, ator);
        }

        Map<Integer, Integer> unidadesPorProduto = new TreeMap<>();
        for (MovimentoEstoque m : plano.estoque()) {
            unidadesPorProduto.merge(m.getIdProduto(), Math.negateExact(m.getQuantidadeDelta()), Math::addExact);
        }
        for (Map.Entry<Integer, Integer> e : unidadesPorProduto.entrySet()) {
            Produto produto = produtoRepository.findById(e.getKey())
                    .orElseThrow(() -> new IllegalStateException("Produto da venda não encontrado: " + e.getKey()));
            entityManager.refresh(produto, LockModeType.PESSIMISTIC_WRITE);
            int saldoAnterior = produto.getQtdUnidade();
            produto.setQtdUnidade(Math.addExact(saldoAnterior, e.getValue()));
            produtoRepository.save(produto);
            movimentacaoEstoqueService.registrarEstoque(produto, TipoMovimentoEstoque.CANCELAMENTO,
                    e.getValue(), saldoAnterior, idEvento, idAtor);
        }

        List<MovimentoVolume> volume = plano.volume().stream()
                .sorted(Comparator.comparing(MovimentoVolume::getIdUnidadeBebida).thenComparing(MovimentoVolume::getId))
                .toList();
        for (MovimentoVolume m : volume) {
            UnidadeBebida unidade = entityManager.find(UnidadeBebida.class, m.getIdUnidadeBebida(),
                    LockModeType.PESSIMISTIC_WRITE);
            if (unidade == null) {
                throw new IllegalStateException("Garrafa da venda não encontrada: " + m.getIdUnidadeBebida());
            }
            int ml = Math.negateExact(m.getMlDelta());
            int mlAntes = unidade.getMlAtual() == null ? 0 : unidade.getMlAtual();
            unidade.setMlAtual(Math.addExact(mlAntes, ml));
            if (unidade.getStatus() == StatusBebida.ESGOTADA && unidade.getMlAtual() > 0) {
                unidade.setStatus(StatusBebida.ABERTO);
                unidade.setEsgotadaEm(null);
            }
            unidadeBebidaRepository.save(unidade);
            movimentacaoEstoqueService.registrarVolume(unidade, TipoMovimentoVolume.CANCELAMENTO, ml, mlAntes,
                    m.getIdProdutoVendido(), idEvento, idAtor);
        }
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }
}
