package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.CancelarVendaDTO;
import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.DevolucaoDTO;
import com.intera.adegaunderground.dto.DevolucaoParcialRequestDTO;
import com.intera.adegaunderground.dto.FiadoDTO;
import com.intera.adegaunderground.dto.HistoricoVendaDTO;
import com.intera.adegaunderground.dto.VendaBigNumberDTO;
import com.intera.adegaunderground.dto.VendaDTO;
import com.intera.adegaunderground.dto.VendaDetalheDTO;
import com.intera.adegaunderground.dto.VendaHistoricoDTO;
import com.intera.adegaunderground.entity.Evento;
import com.intera.adegaunderground.repository.EventoRepository;
import com.intera.adegaunderground.service.CancelamentoVendaService;
import com.intera.adegaunderground.service.CursorPaginationService;
import com.intera.adegaunderground.service.DevolucaoParcialService;
import com.intera.adegaunderground.service.EventoService;
import com.intera.adegaunderground.service.VendaConsultaService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/eventos")
public class EventoController {

    @Autowired
    private EventoRepository eventoRepository;

    @Autowired
    private EventoService eventoService;

    @Autowired
    private VendaConsultaService vendaConsultaService;

    @Autowired
    private CancelamentoVendaService cancelamentoVendaService;

    @Autowired
    private DevolucaoParcialService devolucaoParcialService;

    @Autowired
    private CursorPaginationService pagination;

    @GetMapping
    public ResponseEntity<List<Evento>> listar() {
        return ResponseEntity.ok(eventoRepository.findAll());
    }

    // Histórico de vendas (concluídas e canceladas), paginado por cursor como /produtos/paginados.
    @GetMapping("/vendas/paginados")
    public ResponseEntity<CursorPage<VendaHistoricoDTO>> listarHistoricoVendas(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) Integer idVenda,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim,
            @RequestParam(required = false) Integer idResponsavel,
            @RequestParam(required = false) Integer idCaixa
    ) {
        return ResponseEntity.ok(vendaConsultaService.listarHistorico(
                cursor, limit, idVenda, dataInicio, dataFim, idResponsavel, idCaixa));
    }

    // Regex no id: não captura as rotas fixas como /eventos/fiados.
    @GetMapping("/{id:\\d+}")
    public ResponseEntity<VendaDetalheDTO> detalharVenda(@PathVariable Integer id) {
        return ResponseEntity.ok(vendaConsultaService.detalhar(id));
    }

    // Devolução PARCIAL: a venda continua CONCLUIDA; reembolso na forma escolhida, no caixa aberto informado.
    @PostMapping("/{id:\\d+}/devolucoes")
    public ResponseEntity<DevolucaoDTO> devolverParcial(@PathVariable Integer id,
                                                       @Valid @RequestBody DevolucaoParcialRequestDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(DevolucaoDTO.de(devolucaoParcialService.registrar(id, dto)));
    }

    // Cancelamento TOTAL: devolve estoque, ml e o dinheiro (pelo caixa informado). Devolve o detalhe atualizado.
    @PostMapping("/{id:\\d+}/cancelamento")
    public ResponseEntity<VendaDetalheDTO> cancelarVenda(@PathVariable Integer id,
                                                         @Valid @RequestBody CancelarVendaDTO dto) {
        cancelamentoVendaService.cancelarTotal(id, dto);
        return ResponseEntity.ok(vendaConsultaService.detalhar(id));
    }

    // Contrato do front (main): vendas paginadas por cursor, da mais antiga para a mais nova.
    @GetMapping("/paginados")
    public ResponseEntity<CursorPage<HistoricoVendaDTO>> listarVendasPaginadas(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) LocalDate dataInicio,
            @RequestParam(required = false) LocalDate dataFim
    ) {
        return ResponseEntity.ok(pagination.findSales(cursor, limit, dataInicio, dataFim));
    }

    @GetMapping("/vendas-mes")
    public ResponseEntity<?> buscarVendasMes() {
        VendaBigNumberDTO dto = eventoService.buscarVendasMes();
        return dto == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(dto);
    }

    @GetMapping("/faturamento-dia")
    public ResponseEntity<?> buscarFaturamentoDia() {
        VendaBigNumberDTO dto = eventoService.buscarFaturamentoDia();
        return dto == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(dto);
    }

    @GetMapping("/ranking-funcionarios")
    public ResponseEntity<?> buscarRankFuncionarios() {
        var lista = eventoService.buscarRankFuncionarios();
        return lista == null || lista.isEmpty() ? ResponseEntity.noContent().build() : ResponseEntity.ok(lista);
    }

    @GetMapping("/grafico-dashboard")
    public ResponseEntity<?> buscarGraficoDash(
            @RequestParam LocalDate dataInicio,
            @RequestParam LocalDate dataFim
    ) {

        var lista = eventoService.buscarGraficoDash(dataInicio, dataFim);
        return lista.isEmpty() ? ResponseEntity.noContent().build() : ResponseEntity.ok(lista);
    }

    @GetMapping("/fiados")
    public ResponseEntity<List<FiadoDTO>> listarFiados(

            @RequestParam(required = false)
            LocalDate dataInicio,

            @RequestParam(required = false)
            LocalDate dataFim

    ) {

        if (dataInicio != null || dataFim != null) {

            return ResponseEntity.ok(
                    eventoService.buscarFiadosPorPeriodo(
                            dataInicio,
                            dataFim
                    )
            );
        }

        return ResponseEntity.ok(
                eventoService.buscarTodosClientesFiado()
        );
    }

    @PostMapping("/venda")
    public ResponseEntity<?> registrarVenda(
            @Valid @RequestBody VendaDTO dto
    ) {
        Evento evento = eventoService.salvarVenda(dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(evento);
    }
}