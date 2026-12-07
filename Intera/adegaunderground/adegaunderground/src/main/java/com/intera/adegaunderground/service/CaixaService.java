package com.intera.adegaunderground.service;

import com.intera.adegaunderground.cache.DashboardDadosAlteradosEvent;
import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.CaixaDTO;
import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.FecharCaixaDTO;
import com.intera.adegaunderground.dto.MovimentoCaixaDTO;
import com.intera.adegaunderground.dto.RelatorioCaixaDTO;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.MovimentoCaixa;
import com.intera.adegaunderground.entity.StatusCaixa;
import com.intera.adegaunderground.entity.TipoMovimentoCaixa;
import com.intera.adegaunderground.pagination.CursorCodec;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.CursorQueryRepository;
import com.intera.adegaunderground.repository.DescontosCaixa;
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.MovimentoCaixaRepository;
import com.intera.adegaunderground.repository.ResumoCaixa;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.dto.ResponsavelDTO;
import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class CaixaService {

    private final CaixaRepository caixaRepository;
    private final FuncionarioRepository funcionarioRepository;
    private final EventoPagamentoRepository eventoPagamentoRepository;
    private final MovimentoCaixaRepository movimentoCaixaRepository;
    private final CursorQueryRepository cursorQueryRepository;

    /** Avisa o cache do dashboard (limpo após o commit). Instanciado sem Spring (testes), não faz nada. */
    @Autowired
    private ApplicationEventPublisher eventos = evento -> { };

    public CaixaService(CaixaRepository caixaRepository, FuncionarioRepository funcionarioRepository,
                        EventoPagamentoRepository eventoPagamentoRepository,
                        MovimentoCaixaRepository movimentoCaixaRepository,
                        CursorQueryRepository cursorQueryRepository) {
        this.caixaRepository = caixaRepository;
        this.funcionarioRepository = funcionarioRepository;
        this.eventoPagamentoRepository = eventoPagamentoRepository;
        this.movimentoCaixaRepository = movimentoCaixaRepository;
        this.cursorQueryRepository = cursorQueryRepository;
    }

    /** Abre um caixa em nome do usuário logado. Cada funcionário tem no máximo um caixa aberto. */
    @Transactional
    public Caixa abrir(BigDecimal fundoInicial) {
        Funcionario ator = usuarioLogado();
        // Serializa duas aberturas simultâneas do mesmo usuário (sem a trava, ambas passariam na checagem).
        funcionarioRepository.findParaTravar(ator.getIdFuncionario());
        if (caixaRepository.existsByResponsavelIdFuncionarioAndStatus(ator.getIdFuncionario(), StatusCaixa.ABERTO)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Você já tem um caixa aberto. Feche-o antes de abrir outro.");
        }
        Caixa caixa = new Caixa();
        caixa.setResponsavel(ator);
        caixa.setAbertoEm(LocalDateTime.now());
        caixa.setFundoInicial(fundoInicial.setScale(2, RoundingMode.HALF_UP));
        caixa.setStatus(StatusCaixa.ABERTO);
        eventos.publishEvent(new DashboardDadosAlteradosEvent(DashboardDadosAlteradosEvent.CAIXA_ABERTO));
        return caixaRepository.save(caixa);
    }

    @Transactional(readOnly = true)
    public List<Caixa> listarAbertos() {
        return caixaRepository.findPorStatus(StatusCaixa.ABERTO);
    }

    /** Fecha o caixa com o valor contado; esperado e diferença saem da fórmula única da view do banco. */
    @Transactional
    public Caixa fechar(Integer idCaixa, FecharCaixaDTO dto) {
        // Trava exclusiva PRIMEIRO: espera as vendas em andamento neste caixa terminarem. Qualquer leitura comum
        // antes dela (ex.: buscar o usuário) fixaria o snapshot do MySQL e esconderia essas vendas da soma.
        Caixa caixa = caixaRepository.findParaFechar(idCaixa)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado"));
        Funcionario ator = usuarioLogado();
        if (caixa.getStatus() != StatusCaixa.ABERTO) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Este caixa já foi fechado.");
        }
        BigDecimal esperado = dinheiroEmCaixa(caixa);
        BigDecimal contado = dto.valorContado().setScale(2, RoundingMode.HALF_UP);
        caixa.setValorEsperado(esperado);
        caixa.setValorContado(contado);
        caixa.setDiferenca(contado.subtract(esperado));
        caixa.setObservacao(dto.observacao() == null || dto.observacao().isBlank() ? null : dto.observacao().trim());
        caixa.setFechadoEm(LocalDateTime.now());
        caixa.setFechadoPor(ator);
        caixa.setStatus(StatusCaixa.FECHADO);
        eventos.publishEvent(new DashboardDadosAlteradosEvent(DashboardDadosAlteradosEvent.CAIXA_FECHADO));
        return caixaRepository.save(caixa);
    }

    /**
     * Sangria: retira dinheiro da gaveta. Não pode passar do dinheiro em caixa (o esperado da
     * vw_caixa_resumo), calculado depois da trava exclusiva, com as vendas em andamento já confirmadas.
     */
    @Transactional
    public MovimentoCaixa registrarSangria(Integer idCaixa, BigDecimal valor, String motivo) {
        Caixa caixa = travarParaMovimentar(idCaixa);
        Funcionario ator = usuarioLogado();
        BigDecimal emCaixa = dinheiroEmCaixa(caixa);
        BigDecimal retirada = valor.setScale(2, RoundingMode.HALF_UP);
        if (retirada.compareTo(emCaixa) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A sangria (R$ " + retirada + ") é maior que o dinheiro em caixa (R$ " + emCaixa + ").");
        }
        return salvarMovimento(caixa, TipoMovimentoCaixa.SANGRIA, retirada, motivo, ator, null);
    }

    /** Entrada adicional: reforço de troco ou outro dinheiro que entra na gaveta sem ser venda. */
    @Transactional
    public MovimentoCaixa registrarEntradaAdicional(Integer idCaixa, BigDecimal valor, String motivo) {
        Caixa caixa = travarParaMovimentar(idCaixa);
        Funcionario ator = usuarioLogado();
        return salvarMovimento(caixa, TipoMovimentoCaixa.ENTRADA_ADICIONAL,
                valor.setScale(2, RoundingMode.HALF_UP), motivo, ator, null);
    }

    /**
     * Trava exclusiva do caixa de onde sai uma devolução (a mesma da sangria). O cancelamento chama isto
     * logo depois de travar a venda e antes de qualquer leitura comum, para o saldo lido depois enxergar
     * as vendas e sangrias já confirmadas. Só dá 404 aqui; o status é conferido na devolução, porque uma
     * venda sem parte em dinheiro não depende do caixa.
     */
    @Transactional
    public Caixa travarParaDevolucao(Integer idCaixa) {
        return caixaRepository.findParaMovimentar(idCaixa)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado"));
    }

    /**
     * Devolução em dinheiro, sempre ligada a uma venda. Chamado pelo cancelamento, dentro da transação
     * dele, com o caixa travado por {@link #travarParaDevolucao(Integer)}. Como a sangria, não pode passar
     * do dinheiro em caixa.
     */
    @Transactional
    public MovimentoCaixa registrarDevolucaoDinheiro(Caixa caixaTravado, Integer idEvento, BigDecimal valor,
                                                     String motivo, Funcionario ator) {
        return registrarDevolucaoDinheiro(caixaTravado, idEvento, null, valor, motivo, ator);
    }

    /** Como a anterior, ligada também à devolução parcial ({@code idDevolucao}; nula no cancelamento total). */
    @Transactional
    public MovimentoCaixa registrarDevolucaoDinheiro(Caixa caixaTravado, Integer idEvento, Integer idDevolucao,
                                                     BigDecimal valor, String motivo, Funcionario ator) {
        if (idEvento == null) {
            throw new IllegalArgumentException("A devolução em dinheiro precisa estar ligada a uma venda.");
        }
        if (caixaTravado.getStatus() != StatusCaixa.ABERTO) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Este caixa está fechado. Escolha um caixa aberto para a devolução em dinheiro.");
        }
        BigDecimal devolucao = valor.setScale(2, RoundingMode.HALF_UP);
        BigDecimal emCaixa = dinheiroEmCaixa(caixaTravado);
        if (devolucao.compareTo(emCaixa) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A devolução (R$ " + devolucao + ") é maior que o dinheiro em caixa (R$ " + emCaixa + ").");
        }
        MovimentoCaixa m = novoMovimento(caixaTravado, TipoMovimentoCaixa.DEVOLUCAO_DINHEIRO, devolucao, motivo, ator, idEvento);
        m.setIdDevolucao(idDevolucao);
        return movimentoCaixaRepository.save(m);
    }

    /**
     * Relatório do caixa: dados do fechamento, resumo da view, total por forma e os movimentos da gaveta.
     * Quem tem caixa_abrir_fechar vê qualquer caixa; os demais, só o próprio (403 nos outros).
     */
    @Transactional(readOnly = true)
    public RelatorioCaixaDTO relatorio(Integer idCaixa) {
        Caixa caixa = caixaRepository.findById(idCaixa)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado"));
        if (!UsuarioLogado.temPermissao(PermissaoCodigo.CAIXA_ABRIR_FECHAR)
                && !caixa.getResponsavel().getIdFuncionario().equals(usuarioLogado().getIdFuncionario())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você só pode ver o seu próprio caixa.");
        }
        Funcionario fechadoPor = caixa.getFechadoPor();
        return new RelatorioCaixaDTO(
                CaixaDTO.de(caixa, resumo(idCaixa), descontos(idCaixa), totaisPorForma(idCaixa)),
                caixa.getObservacao(),
                fechadoPor == null ? null : fechadoPor.getIdFuncionario(),
                fechadoPor == null ? null : fechadoPor.getNomeUsuario(),
                movimentoCaixaRepository.findDoCaixa(idCaixa).stream().map(MovimentoCaixaDTO::de).toList());
    }

    /** Resumo do caixa pela fórmula única da vw_caixa_resumo. */
    @Transactional(readOnly = true)
    public ResumoCaixa resumo(Integer idCaixa) {
        return caixaRepository.resumo(idCaixa).orElse(null);
    }

    /** Descontos das vendas CONCLUIDAS do caixa (zero quando não houve). */
    @Transactional(readOnly = true)
    public DescontosCaixa descontos(Integer idCaixa) {
        return descontosEmLote(List.of(idCaixa)).get(idCaixa);
    }

    /** Descontos de vários caixas numa consulta só; todo id pedido vem no mapa (zero quando não houve). */
    private Map<Integer, DescontosCaixa> descontosEmLote(List<Integer> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Integer, DescontosCaixa> porCaixa = new HashMap<>();
        ids.forEach(id -> porCaixa.put(id, DescontosCaixa.zero(id)));
        caixaRepository.descontos(ids).forEach(d -> porCaixa.put(d.idCaixa(), d));
        return porCaixa;
    }

    /** Total recebido no caixa por forma de pagamento (divisão do pagamento no fechamento). */
    @Transactional(readOnly = true)
    public List<TotalFormaPagamentoDTO> totaisPorForma(Integer idCaixa) {
        return eventoPagamentoRepository.totaisPorFormaNoCaixa(idCaixa);
    }

    /**
     * Listagem paginada de caixas (cursor), do mais novo para o mais antigo, com o resumo da vw_caixa_resumo
     * em cada linha ({@code pagamentos} vem vazio; o total por forma fica no relatório). Filtros opcionais e
     * combinados. Sem caixa_abrir_fechar, a lista se limita aos caixas do próprio usuário.
     */
    @Transactional(readOnly = true)
    public CursorPage<CaixaDTO> listar(String cursor, int limit, String status, LocalDate dataInicio,
                                       LocalDate dataFim, Integer idResponsavel) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("O limite deve estar entre 1 e 100.");
        }
        StatusCaixa statusCaixa = status == null || status.isBlank() ? null : statusCaixa(status);
        if (idResponsavel != null && idResponsavel < 1) {
            throw new IllegalArgumentException("O responsável deve ser maior que zero.");
        }
        if (dataInicio != null && dataFim != null && dataInicio.isAfter(dataFim)) {
            throw new IllegalArgumentException("A data inicial não pode ser depois da data final.");
        }
        if (LocalDate.MAX.equals(dataFim)) {
            throw new IllegalArgumentException("Data final fora do intervalo permitido.");
        }
        if (!UsuarioLogado.temPermissao(PermissaoCodigo.CAIXA_ABRIR_FECHAR)) {
            Integer proprio = usuarioLogado().getIdFuncionario();
            if (idResponsavel != null && !idResponsavel.equals(proprio)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Você só pode ver os seus próprios caixas.");
            }
            idResponsavel = proprio;
        }

        String scope = CursorCodec.scope("registers|" + statusCaixa + "|" + dataInicio + "|" + dataFim
                + "|" + idResponsavel);
        int before = CursorCodec.decode(cursor, scope);
        List<Caixa> caixas = cursorQueryRepository.findRegistersBefore(before, limit, statusCaixa,
                dataInicio == null ? null : dataInicio.atStartOfDay(),
                dataFim == null ? null : dataFim.plusDays(1).atStartOfDay(),
                idResponsavel);

        List<Integer> ids = caixas.stream().limit(limit).map(Caixa::getIdCaixa).toList();
        Map<Integer, ResumoCaixa> resumos = ids.isEmpty() ? Map.of() : caixaRepository.resumos(ids).stream()
                .collect(Collectors.toMap(ResumoCaixa::getIdCaixa, r -> r));
        Map<Integer, DescontosCaixa> descontos = descontosEmLote(ids);
        List<CaixaDTO> rows = caixas.stream()
                .map(c -> CaixaDTO.de(c, resumos.get(c.getIdCaixa()), descontos.get(c.getIdCaixa()), List.of()))
                .toList();
        return CursorPage.from(rows, limit, scope, CaixaDTO::id);
    }

    private static StatusCaixa statusCaixa(String status) {
        try {
            return StatusCaixa.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Status deve ser ABERTO ou FECHADO.");
        }
    }

    /** Valida o caixa de uma venda e o trava (compartilhado) até o fim da transação da venda. */
    @Transactional
    public Caixa exigirCaixaAberto(Integer idCaixa) {
        if (idCaixa == null) {
            throw new IllegalArgumentException("Informe o caixa em que a venda será registrada.");
        }
        Caixa caixa = caixaRepository.findParaVenda(idCaixa)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado"));
        if (caixa.getStatus() != StatusCaixa.ABERTO) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Este caixa está fechado. Escolha outro caixa ou abra um novo.");
        }
        return caixa;
    }

    /** Funcionários ativos que podem aparecer como responsável de uma venda. */
    @Transactional(readOnly = true)
    public List<ResponsavelDTO> listarResponsaveis() {
        return funcionarioRepository.findAtivosComPermissao(PermissaoCodigo.VENDAS_REGISTRAR).stream()
                .map(f -> new ResponsavelDTO(f.getIdFuncionario(), f.getNomeUsuario()))
                .toList();
    }

    // Trava exclusiva PRIMEIRO (mesmo motivo do fechamento: não fixar o snapshot antes de esperar as vendas).
    private Caixa travarParaMovimentar(Integer idCaixa) {
        Caixa caixa = caixaRepository.findParaMovimentar(idCaixa)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado"));
        if (caixa.getStatus() != StatusCaixa.ABERTO) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Este caixa já foi fechado.");
        }
        return caixa;
    }

    private BigDecimal dinheiroEmCaixa(Caixa caixa) {
        BigDecimal esperado = caixaRepository.calcularValorEsperado(caixa.getIdCaixa());
        return esperado == null ? caixa.getFundoInicial() : esperado;
    }

    private MovimentoCaixa salvarMovimento(Caixa caixa, TipoMovimentoCaixa tipo, BigDecimal valor, String motivo,
                                           Funcionario ator, Integer idEvento) {
        return movimentoCaixaRepository.save(novoMovimento(caixa, tipo, valor, motivo, ator, idEvento));
    }

    private static MovimentoCaixa novoMovimento(Caixa caixa, TipoMovimentoCaixa tipo, BigDecimal valor, String motivo,
                                                Funcionario ator, Integer idEvento) {
        MovimentoCaixa m = new MovimentoCaixa();
        m.setCaixa(caixa);
        m.setTipo(tipo);
        m.setValor(valor);
        m.setMotivo(motivo.trim());
        m.setFuncionario(ator);
        m.setIdEvento(idEvento);
        m.setCriadoEm(LocalDateTime.now());
        return m;
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }
}
