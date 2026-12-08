package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.MovimentoEstoqueDTO;
import com.intera.adegaunderground.service.EstoqueService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/estoque")
public class EstoqueController {

    private final EstoqueService estoqueService;

    public EstoqueController(EstoqueService estoqueService) {
        this.estoqueService = estoqueService;
    }

    @Operation(summary = "Histórico de movimentações de estoque (unidades), paginado por cursor, do mais recente ao mais antigo")
    @GetMapping("/movimentos")
    public ResponseEntity<CursorPage<MovimentoEstoqueDTO>> movimentos(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) Integer idProduto,
            @RequestParam(required = false) String tipo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim,
            @RequestParam(required = false) Integer idFuncionario
    ) {
        return ResponseEntity.ok(estoqueService.listarMovimentos(cursor, limit, idProduto, tipo, dataInicio, dataFim,
                idFuncionario));
    }
}
