package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.AbrirCaixaDTO;
import com.intera.adegaunderground.dto.CaixaDTO;
import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.FecharCaixaDTO;
import com.intera.adegaunderground.dto.MovimentoCaixaDTO;
import com.intera.adegaunderground.dto.MovimentoCaixaRequestDTO;
import com.intera.adegaunderground.dto.RelatorioCaixaDTO;
import com.intera.adegaunderground.service.CaixaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/caixas")
public class CaixaController {

    private final CaixaService caixaService;

    public CaixaController(CaixaService caixaService) {
        this.caixaService = caixaService;
    }

    @Operation(summary = "Listar os caixas abertos (o PDV escolhe entre eles)")
    @GetMapping("/abertos")
    public ResponseEntity<List<CaixaDTO>> listarAbertos() {
        return ResponseEntity.ok(caixaService.listarAbertos().stream().map(CaixaDTO::de).toList());
    }

    @Operation(summary = "Listar caixas com paginação por cursor (filtros: status, período de abertura, responsável)")
    @GetMapping("/paginados")
    public ResponseEntity<CursorPage<CaixaDTO>> listar(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim,
            @RequestParam(required = false) Integer idResponsavel
    ) {
        return ResponseEntity.ok(caixaService.listar(cursor, limit, status, dataInicio, dataFim, idResponsavel));
    }

    @Operation(summary = "Relatório do caixa: esperado x contado x diferença, resumo, formas de pagamento e movimentos")
    @GetMapping("/{id:\\d+}")
    public ResponseEntity<RelatorioCaixaDTO> relatorio(@PathVariable Integer id) {
        return ResponseEntity.ok(caixaService.relatorio(id));
    }

    @Operation(summary = "Abrir um caixa em nome do usuário logado, com o fundo inicial")
    @PostMapping
    public ResponseEntity<CaixaDTO> abrir(@Valid @RequestBody AbrirCaixaDTO dto) {
        return ResponseEntity.status(201).body(CaixaDTO.de(caixaService.abrir(dto.fundoInicial())));
    }

    @Operation(summary = "Fechar um caixa informando o valor contado; devolve o total por forma de pagamento")
    @PatchMapping("/{id}/fechar")
    public ResponseEntity<CaixaDTO> fechar(@PathVariable Integer id, @Valid @RequestBody FecharCaixaDTO dto) {
        // Depois do fechamento o caixa não recebe mais vendas, então os totais lidos aqui são os finais.
        return ResponseEntity.ok(CaixaDTO.de(caixaService.fechar(id, dto),
                caixaService.resumo(id), caixaService.descontos(id), caixaService.totaisPorForma(id)));
    }

    @Operation(summary = "Registrar sangria (retirada de dinheiro); não pode passar do dinheiro em caixa")
    @PostMapping("/{id}/sangrias")
    public ResponseEntity<MovimentoCaixaDTO> sangria(@PathVariable Integer id,
                                                     @Valid @RequestBody MovimentoCaixaRequestDTO dto) {
        return ResponseEntity.status(201).body(
                MovimentoCaixaDTO.de(caixaService.registrarSangria(id, dto.valor(), dto.motivo())));
    }

    @Operation(summary = "Registrar entrada adicional de dinheiro (ex.: reforço de troco)")
    @PostMapping("/{id}/entradas")
    public ResponseEntity<MovimentoCaixaDTO> entrada(@PathVariable Integer id,
                                                     @Valid @RequestBody MovimentoCaixaRequestDTO dto) {
        return ResponseEntity.status(201).body(
                MovimentoCaixaDTO.de(caixaService.registrarEntradaAdicional(id, dto.valor(), dto.motivo())));
    }
}
