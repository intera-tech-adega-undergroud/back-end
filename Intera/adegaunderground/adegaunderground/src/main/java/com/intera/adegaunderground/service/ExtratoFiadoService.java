package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.ExtratoFiadoDTO;
import com.intera.adegaunderground.dto.ResponsavelDTO;
import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.entity.StatusVenda;
import com.intera.adegaunderground.entity.TipoEvento;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.repository.ExtratoDevolucaoLinha;
import com.intera.adegaunderground.repository.ExtratoEventoLinha;
import com.intera.adegaunderground.repository.ExtratoFiadoQueryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Extrato de fiado do cliente (D-U = 1): vendas fiado (só a parte fiado), recebimentos e devoluções reembolsadas
 * em fiado, do mais recente ao mais antigo, com saldo corrido.
 *
 * <p>O saldo corrido é calculado de trás para frente a partir do saldo atual do cliente (a fonte da verdade):
 * a linha mais recente termina no saldo atual e cada linha anterior termina no saldo da seguinte menos o efeito
 * dela. Assim o extrato fecha com o saldo atual mesmo com dados antigos sem histórico completo. Linhas canceladas
 * aparecem (status CANCELADA) com efeito 0, porque o cancelamento devolveu o efeito.
 */
@Service
public class ExtratoFiadoService {

    private final ClienteRepository clienteRepository;
    private final ExtratoFiadoQueryRepository queries;

    public ExtratoFiadoService(ClienteRepository clienteRepository, ExtratoFiadoQueryRepository queries) {
        this.clienteRepository = clienteRepository;
        this.queries = queries;
    }

    /** Período opcional e semiaberto: [dataInicio 00:00, dataFim + 1 dia 00:00). Sem datas: tudo. */
    @Transactional(readOnly = true)
    public ExtratoFiadoDTO extrato(Integer idCliente, LocalDate dataInicio, LocalDate dataFim) {
        if (dataInicio != null && dataFim != null && dataInicio.isAfter(dataFim)) {
            throw new IllegalArgumentException("A data inicial não pode ser depois da data final.");
        }
        if (LocalDate.MAX.equals(dataFim)) {
            throw new IllegalArgumentException("Data final fora do intervalo permitido.");
        }
        Cliente cliente = clienteRepository.findById(idCliente)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cliente não encontrado"));
        BigDecimal saldoAtual = cliente.getSaldoDevedor() == null ? BigDecimal.ZERO : cliente.getSaldoDevedor();

        // Busca desde o início do período até hoje (sem o fim): as linhas depois do período entram no cálculo
        // do saldo corrido, mas não na resposta.
        LocalDateTime start = dataInicio == null ? null : dataInicio.atStartOfDay();
        LocalDateTime end = dataFim == null ? null : dataFim.plusDays(1).atStartOfDay();
        List<Item> itens = new ArrayList<>();
        for (ExtratoEventoLinha e : queries.eventos(idCliente, start)) {
            Item item = deEvento(e);
            if (item != null) {
                itens.add(item);
            }
        }
        for (ExtratoDevolucaoLinha d : queries.devolucoesEmFiado(idCliente, start)) {
            itens.add(deDevolucao(d));
        }
        itens.sort(Comparator.comparing(Item::dataHora, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Item::chave, Comparator.reverseOrder()));

        List<ExtratoFiadoDTO.Linha> linhas = new ArrayList<>();
        BigDecimal saldo = saldoAtual;
        for (Item item : itens) {
            if (end == null || item.dataHora() == null || item.dataHora().isBefore(end)) {
                linhas.add(item.linha(saldo));
            }
            saldo = saldo.subtract(item.efeito());
        }
        // saldo agora = saldo antes da linha mais antiga buscada, ou seja, no início do período.
        return new ExtratoFiadoDTO(cliente.getIdCliente(), cliente.getNome(), saldoAtual, dataInicio, dataFim,
                saldo, linhas);
    }

    /** Venda sem parte fiado não entra. Venda antiga sem divisão de pagamento: fiado = total se pago = false. */
    private static Item deEvento(ExtratoEventoLinha e) {
        boolean cancelada = e.status() == StatusVenda.CANCELADA;
        ResponsavelDTO funcionario = e.idFuncionario() == null ? null
                : new ResponsavelDTO(e.idFuncionario(), e.funcionario());
        if (e.tipo() == TipoEvento.RECEBIMENTO) {
            BigDecimal valor = zeroSeNulo(e.total());
            return new Item("RECEBIMENTO", e.idEvento(), null, e.dataHora(), e.status().name(), valor,
                    cancelada ? BigDecimal.ZERO : valor.negate(), e.formaPagamento(), e.idCaixa(), funcionario,
                    e.descricao(), e.canceladoEm(), e.motivoCancelamento(), 2L * e.idEvento());
        }
        BigDecimal fiado = e.quantidadePagamentos() != null && e.quantidadePagamentos() > 0
                ? zeroSeNulo(e.valorFiado())
                : Boolean.FALSE.equals(e.pago()) ? zeroSeNulo(e.total()) : BigDecimal.ZERO;
        if (fiado.signum() <= 0) {
            return null;
        }
        return new Item("VENDA", e.idEvento(), null, e.dataHora(), e.status().name(), fiado,
                cancelada ? BigDecimal.ZERO : fiado, e.formaPagamento(), e.idCaixa(), funcionario, null,
                e.canceladoEm(), e.motivoCancelamento(), 2L * e.idEvento());
    }

    private static Item deDevolucao(ExtratoDevolucaoLinha d) {
        BigDecimal valor = zeroSeNulo(d.valor());
        return new Item("DEVOLUCAO", d.idEvento(), d.idDevolucao(), d.dataHora(), StatusVenda.CONCLUIDA.name(),
                valor, valor.negate(), null, d.idCaixa(),
                d.idFuncionario() == null ? null : new ResponsavelDTO(d.idFuncionario(), d.funcionario()),
                d.motivo(), null, null, 2L * d.idDevolucao() + 1);
    }

    private static BigDecimal zeroSeNulo(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    /** {@code chave} desempata linhas no mesmo instante (id maior = mais recente). */
    private record Item(String tipo, Integer idEvento, Integer idDevolucao, LocalDateTime dataHora, String status,
                        BigDecimal valor, BigDecimal efeito, String formaPagamento, Integer idCaixa,
                        ResponsavelDTO funcionario, String descricao, LocalDateTime canceladoEm,
                        String motivoCancelamento, long chave) {
        ExtratoFiadoDTO.Linha linha(BigDecimal saldoApos) {
            return new ExtratoFiadoDTO.Linha(tipo, idEvento, idDevolucao, dataHora, status, valor, efeito, saldoApos,
                    formaPagamento, idCaixa, funcionario, descricao, canceladoEm, motivoCancelamento);
        }
    }
}
