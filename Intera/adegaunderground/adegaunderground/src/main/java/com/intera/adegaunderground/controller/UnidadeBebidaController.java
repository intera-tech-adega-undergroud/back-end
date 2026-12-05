package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.MovimentoVolumeDTO;
import com.intera.adegaunderground.dto.SaidaVolumeRequestDTO;
import com.intera.adegaunderground.entity.StatusBebida;
import com.intera.adegaunderground.service.UnidadeBebidaService;
import com.intera.adegaunderground.entity.UnidadeBebida;
import com.intera.adegaunderground.repository.UnidadeBebidaRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.entity.Produto;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/unidadesBebidas")
public class UnidadeBebidaController {

    @Autowired
    private UnidadeBebidaRepository unidadeBebidaRepository;

    @Autowired
    private ProdutoRepository produtoRepository;

    @Autowired
    private UnidadeBebidaService unidadeBebidaService;

    @GetMapping
    public ResponseEntity<List<UnidadeBebida>> listarUnidades() {
        return ResponseEntity.ok(unidadeBebidaRepository.findAll());
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> listaPorId(@PathVariable Integer id) {
        return unidadeBebidaRepository.findById(id)
                .map(unidade -> ResponseEntity.ok(unidade))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/status/{status}")
    public ResponseEntity<?> listaPorStatus(@PathVariable StatusBebida status) {
        return ResponseEntity.ok(unidadeBebidaRepository.findByStatus(status));
    }

    /** Movimentos de ml da garrafa (venda, abertura, amostra, perda, ajuste, cancelamento), mais recente primeiro. */
    @GetMapping("/{id}/movimentos")
    public ResponseEntity<List<MovimentoVolumeDTO>> movimentos(@PathVariable Integer id) {
        return ResponseEntity.ok(unidadeBebidaService.movimentos(id));
    }

    /** Amostra ou perda de ml (D-H): 409 se o ml passar do volume atual ou se a garrafa não estiver aberta. */
    @PostMapping("/{id}/saidas")
    public ResponseEntity<MovimentoVolumeDTO> registrarSaida(@PathVariable Integer id,
                                                             @Valid @RequestBody SaidaVolumeRequestDTO dto) {
        return ResponseEntity.status(201).body(unidadeBebidaService.registrarSaida(id, dto));
    }

    /** Atualiza o cadastro; a mudança de mlAtual é gravada como movimento AJUSTE com o usuário (D-I). */
    @PutMapping("/{id}")
    public ResponseEntity<?> atualizar(@PathVariable Integer id, @Valid @RequestBody UnidadeBebida unidade) {
        return ResponseEntity.ok(unidadeBebidaService.atualizar(id, unidade));
    }

    @PostMapping
    public ResponseEntity<?> cadastrar(@Valid @RequestBody UnidadeBebida unidade) {
        if (unidade.getIdUnidadeBebida() != null) {
            throw new IllegalArgumentException("Não envie idUnidadeBebida no cadastro; o banco gera esse campo.");
        }
        unidade.setProduto(findProduct(unidade));
        UnidadeBebida nova = unidadeBebidaRepository.save(unidade);
        return ResponseEntity.status(201).body(nova);
    }

    /** Exclui a garrafa; 409 se ela já tem movimentos de ml (D-I). */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deletar(@PathVariable Integer id) {
        unidadeBebidaService.excluir(id);
        return ResponseEntity.noContent().build();
    }

    private Produto findProduct(UnidadeBebida unidade) {
        Integer id = unidade.getProduto().getIdProduto();
        if (id == null) {
            throw new IllegalArgumentException("Informe produto.idProduto.");
        }
        return produtoRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado."));
    }
}
