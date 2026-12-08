package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.PrecoPromocionalDTO;
import com.intera.adegaunderground.dto.PromocaoAtivoDTO;
import com.intera.adegaunderground.dto.PromocaoDTO;
import com.intera.adegaunderground.dto.PromocaoRequestDTO;
import com.intera.adegaunderground.service.PromocaoService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Promoções (item 16). Escrita: produtos_preco; leitura: produtos_ver (regras em SecurityConfig). */
@RestController
@RequestMapping("/promocoes")
public class PromocaoController {

    private final PromocaoService promocaoService;

    public PromocaoController(PromocaoService promocaoService) {
        this.promocaoService = promocaoService;
    }

    @GetMapping
    public List<PromocaoDTO> listar(@RequestParam(required = false) Boolean vigentes,
                                    @RequestParam(required = false) Integer idProduto,
                                    @RequestParam(required = false) Integer idCategoria) {
        return promocaoService.listar(vigentes, idProduto, idCategoria);
    }

    /** Preço promocional de agora por produto, para o PDV (o back é a fonte da verdade). */
    @GetMapping("/vigentes")
    public List<PrecoPromocionalDTO> vigentes(@RequestParam(required = false) Integer idProduto) {
        return promocaoService.vigentes(idProduto);
    }

    @GetMapping("/{id:\\d+}")
    public PromocaoDTO detalhar(@PathVariable Integer id) {
        return promocaoService.detalhar(id);
    }

    @PostMapping
    public ResponseEntity<PromocaoDTO> criar(@Valid @RequestBody PromocaoRequestDTO dto) {
        return ResponseEntity.status(201).body(promocaoService.criar(dto));
    }

    @PutMapping("/{id:\\d+}")
    public PromocaoDTO atualizar(@PathVariable Integer id, @Valid @RequestBody PromocaoRequestDTO dto) {
        return promocaoService.atualizar(id, dto);
    }

    @PatchMapping("/{id:\\d+}/ativo")
    public PromocaoDTO alterarAtivo(@PathVariable Integer id, @Valid @RequestBody PromocaoAtivoDTO dto) {
        return promocaoService.alterarAtivo(id, dto.ativo());
    }
}
