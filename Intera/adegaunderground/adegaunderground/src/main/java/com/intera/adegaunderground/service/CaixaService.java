package com.intera.adegaunderground.service;

import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.CaixaDTO;
import com.intera.adegaunderground.dto.FecharCaixaDTO;
import com.intera.adegaunderground.dto.MovimentoCaixaDTO;
import com.intera.adegaunderground.dto.RelatorioCaixaDTO;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.MovimentoCaixa;
import com.intera.adegaunderground.entity.StatusCaixa;
import com.intera.adegaunderground.entity.TipoMovimentoCaixa;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.MovimentoCaixaRepository;
import com.intera.adegaunderground.repository.ResumoCaixa;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.dto.ResponsavelDTO;
import com.intera.adegaunderground.dto.TotalFormaPagamentoDTO;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class CaixaService {

    private final CaixaRepository caixaRepository;
    private final FuncionarioRepository funcionarioRepository;
    private final EventoPagamentoRepository eventoPagamentoRepository;
    private final MovimentoCaixaRepository movimentoCaixaRepository;

    public CaixaService(CaixaRepository caixaRepository, FuncionarioRepository funcionarioRepository,
                        EventoPagamentoRepository eventoPagamentoRepository,
                        MovimentoCaixaRepository movimentoCaixaRepository) {
        this.caixaRepository = caixaRepository;
        this.funcionarioRepository = funcionarioRepository;
        this.eventoPagamentoRepository = eventoPagamentoRepository;
        this.movimentoCaixaRepository = movimentoCaixaRepository;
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
        return salvarMovimento(caixaTravado, TipoMovimentoCaixa.DEVOLUCAO_DINHEIRO, devolucao, motivo, ator, idEvento);
    }

    /** Relatório do caixa: dados do fechamento, resumo da view, total por forma e os movimentos da gaveta. */
    @Transactional(readOnly = true)
    public RelatorioCaixaDTO relatorio(Integer idCaixa) {
        Caixa caixa = caixaRepository.findById(idCaixa)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado"));
        Funcionario fechadoPor = caixa.getFechadoPor();
        return new RelatorioCaixaDTO(
                CaixaDTO.de(caixa, resumo(idCaixa), totaisPorForma(idCaixa)),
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

    /** Total recebido no caixa por forma de pagamento (divisão do pagamento no fechamento). */
    @Transactional(readOnly = true)
    public List<TotalFormaPagamentoDTO> totaisPorForma(Integer idCaixa) {
        return eventoPagamentoRepository.totaisPorFormaNoCaixa(idCaixa);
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
        MovimentoCaixa m = new MovimentoCaixa();
        m.setCaixa(caixa);
        m.setTipo(tipo);
        m.setValor(valor);
        m.setMotivo(motivo.trim());
        m.setFuncionario(ator);
        m.setIdEvento(idEvento);
        m.setCriadoEm(LocalDateTime.now());
        return movimentoCaixaRepository.save(m);
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }
}
