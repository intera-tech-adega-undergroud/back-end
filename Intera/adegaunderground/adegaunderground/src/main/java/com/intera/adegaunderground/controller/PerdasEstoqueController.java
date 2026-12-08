package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.ResumoPerdasDTO;
import com.intera.adegaunderground.service.ResumoPerdasService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** Valor das perdas e amostras de estoque (unidades e ml). */
@RestController
@RequestMapping("/estoque/perdas")
public class PerdasEstoqueController {

    private final ResumoPerdasService resumoPerdasService;

    public PerdasEstoqueController(ResumoPerdasService resumoPerdasService) {
        this.resumoPerdasService = resumoPerdasService;
    }

    @Operation(summary = "Total em R$ de perdas e amostras no período (livros de unidades e de ml), por tipo; registros contam movimentos")
    @GetMapping("/resumo")
    public ResponseEntity<ResumoPerdasDTO> resumo(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim
    ) {
        return ResponseEntity.ok(resumoPerdasService.resumo(dataInicio, dataFim));
    }
}
