package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.FiadoDTO;
import com.intera.adegaunderground.dto.CancelarRecebimentoDTO;
import com.intera.adegaunderground.dto.PagamentoFiadoDTO;
import com.intera.adegaunderground.dto.RecebimentoFiadoDTO;
import com.intera.adegaunderground.service.RecebimentoFiadoService;
import com.intera.adegaunderground.service.EventoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import com.intera.adegaunderground.dto.CreditPageDTO;
import com.intera.adegaunderground.service.CursorPaginationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/fiados")
public class FiadoController {

    @Autowired
    private EventoService eventoService;

    @Autowired
    private CursorPaginationService pagination;

    @Autowired
    private RecebimentoFiadoService recebimentoFiadoService;

    @GetMapping("/paginados")
    public ResponseEntity<CreditPageDTO> listCreditPage(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "5") int limit,
            @RequestParam(defaultValue = "Todos") String status,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate dataInicio,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate dataFim
    ) {
        return ResponseEntity.ok(
                pagination.findCredit(
                        cursor,
                        limit,
                        status,
                        dataInicio,
                        dataFim
                )
        );
    }

    @GetMapping
    public ResponseEntity<List<FiadoDTO>> listarFiados(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate dataInicio,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate dataFim
    ) {
        if (dataInicio == null && dataFim == null) {
            return ResponseEntity.ok(eventoService.buscarTodosClientesFiado());
        }

        return ResponseEntity.ok(eventoService.buscarFiadosPorPeriodo(dataInicio, dataFim));
    }

    /** D-T: grava o recebimento (evento RECEBIMENTO no caixa) e devolve o recebimento com o saldo atualizado. */
    @PostMapping("/pagamento")
    public ResponseEntity<RecebimentoFiadoDTO> pagarFiado(@Valid @RequestBody PagamentoFiadoDTO dto) {
        return ResponseEntity.status(201).body(recebimentoFiadoService.registrar(dto));
    }

    /** D-W: estorna um recebimento de fiado lançado errado (permissão vendas_cancelar). */
    @PostMapping("/recebimentos/{id:\\d+}/cancelamento")
    public ResponseEntity<RecebimentoFiadoDTO> cancelarRecebimento(@PathVariable Integer id,
                                                                   @Valid @RequestBody CancelarRecebimentoDTO dto) {
        return ResponseEntity.ok(recebimentoFiadoService.cancelar(id, dto));
    }
}
