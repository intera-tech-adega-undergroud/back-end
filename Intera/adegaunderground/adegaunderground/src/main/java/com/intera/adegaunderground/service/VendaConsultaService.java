package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.ItemVendaDetalheDTO;
import com.intera.adegaunderground.dto.PagamentoVendaDTO;
import com.intera.adegaunderground.dto.VendaDetalheDTO;
import com.intera.adegaunderground.entity.Evento;
import com.intera.adegaunderground.entity.TipoEvento;
import com.intera.adegaunderground.repository.EventoPagamentoRepository;
import com.intera.adegaunderground.repository.EventoRepository;
import com.intera.adegaunderground.repository.ItemEventoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Consultas de leitura de vendas já registradas (detalhamento com itens e divisão do pagamento). */
@Service
public class VendaConsultaService {

    private final EventoRepository eventoRepository;
    private final ItemEventoRepository itemEventoRepository;
    private final EventoPagamentoRepository eventoPagamentoRepository;

    public VendaConsultaService(EventoRepository eventoRepository,
                                ItemEventoRepository itemEventoRepository,
                                EventoPagamentoRepository eventoPagamentoRepository) {
        this.eventoRepository = eventoRepository;
        this.itemEventoRepository = itemEventoRepository;
        this.eventoPagamentoRepository = eventoPagamentoRepository;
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
