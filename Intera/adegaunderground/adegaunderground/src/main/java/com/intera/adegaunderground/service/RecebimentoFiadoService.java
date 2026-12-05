package com.intera.adegaunderground.service;

import com.intera.adegaunderground.config.UsuarioLogado;
import com.intera.adegaunderground.dto.PagamentoFiadoDTO;
import com.intera.adegaunderground.dto.RecebimentoFiadoDTO;
import com.intera.adegaunderground.entity.Caixa;
import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.entity.Evento;
import com.intera.adegaunderground.entity.EventoPagamento;
import com.intera.adegaunderground.entity.FormaPagamento;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.StatusCaixa;
import com.intera.adegaunderground.entity.StatusVenda;
import com.intera.adegaunderground.entity.TipoEvento;
import com.intera.adegaunderground.repository.CaixaRepository;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.EventoRepository;
import com.intera.adegaunderground.repository.FormaPagamentoRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

/**
 * Pagamento de fiado (D-T = 1): grava um evento RECEBIMENTO (cliente, caixa, funcionário, total = valor, sem
 * desconto) com um evento_pagamento na forma recebida, e abate o saldo devedor do cliente.
 *
 * <p>O caixa aberto é obrigatório para qualquer forma: o recebimento entra nos totais por forma do caixa e, em
 * dinheiro, no esperado da gaveta (vw_caixa_resumo soma todos os pagamentos dos eventos do caixa).
 *
 * <p>Travas na ordem da venda: caixa (compartilhada, a mesma da venda; o fechamento espera) e depois o cliente
 * (exclusiva), para o saldo não perder atualização com venda fiado ou outro pagamento simultâneo.
 */
@Service
public class RecebimentoFiadoService {

    private static final Logger logger = LoggerFactory.getLogger(RecebimentoFiadoService.class);

    private final ClienteRepository clienteRepository;
    private final CaixaRepository caixaRepository;
    private final FormaPagamentoRepository formaPagamentoRepository;
    private final EventoRepository eventoRepository;
    private final EventoPagamentoRepository eventoPagamentoRepository;
    private final FuncionarioRepository funcionarioRepository;

    public RecebimentoFiadoService(ClienteRepository clienteRepository,
                                   CaixaRepository caixaRepository,
                                   FormaPagamentoRepository formaPagamentoRepository,
                                   EventoRepository eventoRepository,
                                   EventoPagamentoRepository eventoPagamentoRepository,
                                   FuncionarioRepository funcionarioRepository) {
        this.clienteRepository = clienteRepository;
        this.caixaRepository = caixaRepository;
        this.formaPagamentoRepository = formaPagamentoRepository;
        this.eventoRepository = eventoRepository;
        this.eventoPagamentoRepository = eventoPagamentoRepository;
        this.funcionarioRepository = funcionarioRepository;
    }

    @Transactional
    public RecebimentoFiadoDTO registrar(PagamentoFiadoDTO dto) {
        if (dto.valorPagamento() == null || dto.valorPagamento().signum() <= 0) {
            throw new IllegalArgumentException("Informe cliente e valor de pagamento maior que zero.");
        }
        BigDecimal valor = dto.valorPagamento().setScale(2, RoundingMode.HALF_UP);
        FormaPagamento forma = forma(dto.formaPagamento());
        Funcionario ator = usuarioLogado();

        Caixa caixa = caixa(dto.idCaixa(), ator);
        Cliente cliente = clienteRepository.findParaMovimentar(dto.idCliente())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cliente não encontrado"));

        BigDecimal saldoAnterior = cliente.getSaldoDevedor() == null ? BigDecimal.ZERO : cliente.getSaldoDevedor();
        if (valor.compareTo(saldoAnterior) > 0) {
            throw new IllegalArgumentException("Valor de pagamento maior que a dívida (saldo devedor R$ "
                    + saldoAnterior.setScale(2, RoundingMode.HALF_UP) + ").");
        }
        BigDecimal saldoPosterior = saldoAnterior.subtract(valor);
        cliente.setSaldoDevedor(saldoPosterior);
        clienteRepository.save(cliente);

        String observacao = dto.observacao() == null || dto.observacao().isBlank() ? null : dto.observacao().trim();
        Evento evento = new Evento();
        evento.setTipo(TipoEvento.RECEBIMENTO);
        evento.setDataHoraEvento(LocalDateTime.now());
        evento.setCliente(cliente);
        evento.setCaixa(caixa);
        evento.setFuncionario(ator);
        evento.setExecutor(ator);
        evento.setFormaPagamento(forma.getDescricao());
        evento.setPago(true);
        evento.setDescricao(observacao);
        evento.setSubtotal(valor);
        evento.setDescontoValor(BigDecimal.ZERO.setScale(2));
        evento.setTotal(valor);
        evento.setStatus(StatusVenda.CONCLUIDA);
        evento.setValoresEstimados(false);
        Evento salvo = eventoRepository.save(evento);

        EventoPagamento pagamento = new EventoPagamento();
        pagamento.setEvento(salvo);
        pagamento.setFormaPagamento(forma);
        pagamento.setValorRecebido(valor);
        pagamento.setValorAplicado(valor);
        pagamento.setTroco(BigDecimal.ZERO.setScale(2));
        eventoPagamentoRepository.save(pagamento);

        logger.info("fiado_recebimento_registrado idEvento={} idCliente={} idCaixa={} idFuncionario={} forma={}"
                        + " valor={} saldoAnterior={} saldoPosterior={}",
                salvo.getIdEvento(), cliente.getIdCliente(), caixa.getIdCaixa(), ator.getIdFuncionario(),
                forma.getCodigo(), valor, saldoAnterior, saldoPosterior);

        return new RecebimentoFiadoDTO(salvo.getIdEvento(), cliente.getIdCliente(), cliente.getNome(), valor,
                forma.getCodigo(), forma.getDescricao(), caixa.getIdCaixa(), ator.getIdFuncionario(),
                ator.getNomeUsuario(), observacao, salvo.getDataHoraEvento(), saldoAnterior, saldoPosterior);
    }

    /** Código exato (DINHEIRO, PIX...) ou o texto antigo do front; FIADO (gera saldo devedor) não serve. */
    private FormaPagamento forma(String informada) {
        String texto = informada == null ? "" : informada.trim();
        Optional<FormaPagamento> forma = formaPagamentoRepository.findByCodigoAndAtivoTrue(texto.toUpperCase(Locale.ROOT));
        if (forma.isEmpty()) {
            String codigo = EventoService.codigoDaFormaLegada(texto);
            forma = codigo == null ? Optional.empty() : formaPagamentoRepository.findByCodigoAndAtivoTrue(codigo);
        }
        FormaPagamento encontrada = forma
                .orElseThrow(() -> new IllegalArgumentException("Forma de pagamento inválida: " + texto));
        if (Boolean.TRUE.equals(encontrada.getGeraSaldoDevedor())) {
            throw new IllegalArgumentException("O pagamento de fiado não pode ser feito em fiado. "
                    + "Use dinheiro, Pix ou cartão.");
        }
        return encontrada;
    }

    /**
     * Caixa informado (com a regra de posse: sem caixa_abrir_fechar, só o próprio = 403) ou, sem idCaixa, o caixa
     * aberto do usuário (409 se não houver). Trava compartilhada, a mesma da venda. Caixa fechado = 409.
     */
    private Caixa caixa(Integer idCaixa, Funcionario ator) {
        Integer id = idCaixa;
        if (id == null) {
            id = caixaRepository.idsAbertosDoResponsavel(ator.getIdFuncionario()).stream().findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                            "Você não tem caixa aberto. Abra um caixa (ou informe idCaixa) para registrar o"
                                    + " pagamento do fiado."));
        }
        Caixa caixa = caixaRepository.findParaVenda(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Caixa não encontrado"));
        if (!UsuarioLogado.temPermissao(PermissaoCodigo.CAIXA_ABRIR_FECHAR)
                && (caixa.getResponsavel() == null
                || !ator.getIdFuncionario().equals(caixa.getResponsavel().getIdFuncionario()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Você só pode registrar pagamento de fiado no seu próprio caixa.");
        }
        if (caixa.getStatus() != StatusCaixa.ABERTO) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Este caixa está fechado. Escolha outro caixa ou abra um novo.");
        }
        return caixa;
    }

    private Funcionario usuarioLogado() {
        String email = UsuarioLogado.email()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }
}
