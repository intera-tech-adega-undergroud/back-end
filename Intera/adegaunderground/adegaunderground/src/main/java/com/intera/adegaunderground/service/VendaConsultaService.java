package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.ItemVendaDetalheDTO;
import com.intera.adegaunderground.dto.PagamentoVendaDTO;
import com.intera.adegaunderground.dto.VendaDetalheDTO;
import com.intera.adegaunderground.dto.VendaHistoricoDTO;
import com.intera.adegaunderground.entity.Evento;
import com.intera.adegaunderground.entity.EventoPagamento;
import com.intera.adegaunderground.entity.TipoEvento;
import com.intera.adegaunderground.pagination.CursorCodec;
import com.intera.adegaunderground.repository.CursorQueryRepository;
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.EventoRepository;
import com.intera.adegaunderground.repository.ItemEventoRepository;
import com.intera.adegaunderground.repository.VendaHistoricoLinha;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Consultas de leitura de vendas já registradas (histórico paginado e detalhamento). */
@Service
public class VendaConsultaService {

    private final EventoRepository eventoRepository;
    private final ItemEventoRepository itemEventoRepository;
    private final EventoPagamentoRepository eventoPagamentoRepository;
    private final CursorQueryRepository cursorQueryRepository;

    public VendaConsultaService(EventoRepository eventoRepository,
                                ItemEventoRepository itemEventoRepository,
                                EventoPagamentoRepository eventoPagamentoRepository,
                                CursorQueryRepository cursorQueryRepository) {
        this.eventoRepository = eventoRepository;
        this.itemEventoRepository = itemEventoRepository;
        this.eventoPagamentoRepository = eventoPagamentoRepository;
        this.cursorQueryRepository = cursorQueryRepository;
    }

    /**
     * Histórico de vendas (concluídas e canceladas), da mais nova para a mais antiga, com paginação por
     * cursor como as demais listas paginadas. Os filtros são opcionais e se combinam (E). O período usa
     * datas do calendário, com as duas pontas incluídas.
     */
    @Transactional(readOnly = true)
    public CursorPage<VendaHistoricoDTO> listarHistorico(String cursor, int limit, Integer idVenda,
                                                         LocalDate dataInicio, LocalDate dataFim,
                                                         Integer idResponsavel, Integer idCaixa) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("O limite deve estar entre 1 e 100.");
        }
        exigirPositivo(idVenda, "O número da venda");
        exigirPositivo(idResponsavel, "O responsável");
        exigirPositivo(idCaixa, "O caixa");
        if (dataInicio != null && dataFim != null && dataInicio.isAfter(dataFim)) {
            throw new IllegalArgumentException("A data inicial não pode ser depois da data final.");
        }
        if (LocalDate.MAX.equals(dataFim)) {
            throw new IllegalArgumentException("Data final fora do intervalo permitido.");
        }

        // O cursor só vale para os mesmos filtros com que foi gerado.
        String scope = CursorCodec.scope("sales|" + idVenda + "|" + dataInicio + "|" + dataFim
                + "|" + idResponsavel + "|" + idCaixa);
        int before = CursorCodec.decode(cursor, scope);

        List<VendaHistoricoLinha> linhas = cursorQueryRepository.findSalesBefore(before, limit, idVenda,
                dataInicio == null ? null : dataInicio.atStartOfDay(),
                dataFim == null ? null : dataFim.plusDays(1).atStartOfDay(),
                idResponsavel, idCaixa);

        Map<Integer, String> formas = resumirPagamentos(linhas.stream().limit(limit).map(VendaHistoricoLinha::id).toList());
        List<VendaHistoricoDTO> rows = linhas.stream()
                .map(l -> new VendaHistoricoDTO(l.id(), l.dataHora(), l.status().name(), l.idResponsavel(),
                        l.responsavel(), l.idCaixa(), l.total(), l.descontoValor(),
                        formas.getOrDefault(l.id(), l.formaPagamentoLegado()), l.valoresEstimados()))
                .toList();
        return CursorPage.from(rows, limit, scope, VendaHistoricoDTO::id);
    }

    /** "Dinheiro + Pix": formas distintas na ordem em que foram registradas. Venda sem divisão fica de fora. */
    private Map<Integer, String> resumirPagamentos(List<Integer> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Integer, Set<String>> porVenda = new LinkedHashMap<>();
        for (EventoPagamento p : eventoPagamentoRepository.findDivisaoDasVendas(ids)) {
            porVenda.computeIfAbsent(p.getEvento().getIdEvento(), k -> new LinkedHashSet<>())
                    .add(p.getFormaPagamento().getDescricao());
        }
        Map<Integer, String> resumo = new LinkedHashMap<>();
        porVenda.forEach((id, nomes) -> resumo.put(id, String.join(" + ", nomes)));
        return resumo;
    }

    private static void exigirPositivo(Integer valor, String campo) {
        if (valor != null && valor < 1) {
            throw new IllegalArgumentException(campo + " deve ser maior que zero.");
        }
    }

    @Transactional(readOnly = true)
    public VendaDetalheDTO detalhar(Integer idEvento) {
        Evento evento = eventoRepository.findById(idEvento.longValue())
                .filter(e -> e.getTipo() == TipoEvento.VENDA)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Venda não encontrada"));
        return VendaDetalheDTO.de(
                evento,
                itemEventoRepository.findItensDaVenda(idEvento).stream().map(ItemVendaDetalheDTO::de).toList(),
                eventoPagamentoRepository.findDivisaoDaVenda(idEvento).stream().map(PagamentoVendaDTO::de).toList()
        );
    }
}
