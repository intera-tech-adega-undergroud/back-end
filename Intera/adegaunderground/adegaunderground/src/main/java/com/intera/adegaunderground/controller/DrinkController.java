package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.BaixaDrinkDTO;
import com.intera.adegaunderground.dto.BaixaDrinkRequestDTO;
import com.intera.adegaunderground.service.BaixaDeDrinkService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Operações de estoque do DRINK pronto (o drink não tem saldo próprio; saem os ingredientes da composição). */
@RestController
@RequestMapping("/drinks")
public class DrinkController {

    private final BaixaDeDrinkService baixaDeDrinkService;

    public DrinkController(BaixaDeDrinkService baixaDeDrinkService) {
        this.baixaDeDrinkService = baixaDeDrinkService;
    }

    @Operation(summary = "Perda ou amostra de drinks prontos: baixa os ingredientes pela composição, tudo ou nada (permissão estoque_perdas)")
    @PostMapping("/{id:\\d+}/baixas")
    public ResponseEntity<BaixaDrinkDTO> registrarBaixa(@PathVariable Integer id,
                                                        @Valid @RequestBody BaixaDrinkRequestDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(baixaDeDrinkService.registrar(id, dto));
    }
}
