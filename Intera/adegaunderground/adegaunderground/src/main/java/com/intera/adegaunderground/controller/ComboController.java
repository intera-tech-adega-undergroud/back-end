package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.ComboDTO;
import com.intera.adegaunderground.dto.ComboLinhaDTO;
import com.intera.adegaunderground.dto.ComponentesComboRequestDTO;
import com.intera.adegaunderground.service.ComboService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Composição de COMBO e DRINK (tbl_combo); o caminho /combos é mantido para os dois. */
@RestController
@RequestMapping("/combos")
public class ComboController {

    private final ComboService comboService;

    public ComboController(ComboService comboService) {
        this.comboService = comboService;
    }

    @Operation(summary = "Composição de todos os combos e drinks, uma linha por componente (produtoPai, produtoFilho, quantidade, quantidadeMl)")
    @GetMapping
    public ResponseEntity<List<ComboLinhaDTO>> listar() {
        return ResponseEntity.ok(comboService.listar());
    }

    @Operation(summary = "Um combo ou drink com a lista de componentes, quantidades e ml")
    @GetMapping("/{id:\\d+}")
    public ResponseEntity<ComboDTO> buscar(@PathVariable Integer id) {
        return ResponseEntity.ok(comboService.buscar(id));
    }

    @Operation(summary = "Substitui a composição inteira do combo ou drink; quantidadeMl só em DRINK (permissão produtos_criar)")
    @PutMapping("/{id:\\d+}/componentes")
    public ResponseEntity<ComboDTO> substituirComponentes(@PathVariable Integer id,
                                                          @Valid @RequestBody ComponentesComboRequestDTO dto) {
        return ResponseEntity.ok(comboService.substituirComponentes(id, dto));
    }
}
