package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.ClienteRequestDTO;
import com.intera.adegaunderground.dto.ExtratoFiadoDTO;
import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.service.ClienteService;
import com.intera.adegaunderground.service.ExtratoFiadoService;
import org.springframework.format.annotation.DateTimeFormat;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/clientes")
public class ClienteController {

    @Autowired
    private ClienteRepository clienteRepository;

    @Autowired
    private ExtratoFiadoService extratoFiadoService;

    @Autowired
    private ClienteService clienteService;

    /**
     * Extrato de fiado do cliente (D-U): vendas fiado, recebimentos e devoluções em fiado com saldo corrido.
     * Datas AAAA-MM-DD opcionais (padrão: tudo). Permissão vendas_registrar (a mesma de /fiados/**).
     */
    @GetMapping("/{id:\\d+}/fiado")
    public ResponseEntity<ExtratoFiadoDTO> extratoFiado(
            @PathVariable Integer id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim) {
        return ResponseEntity.ok(extratoFiadoService.extrato(id, dataInicio, dataFim));
    }

    @GetMapping
    public ResponseEntity<List<Cliente>> listarClientes() {
        return ResponseEntity.ok(clienteRepository.findAll());
    }

    @GetMapping("/ordeneddivida")
    public ResponseEntity<List<Cliente>> ordenarPorDivida() {
        return ResponseEntity.ok(clienteRepository.findAll(
                Sort.by(Sort.Direction.DESC, "saldoDevedor").and(Sort.by("idCliente"))));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> listaPorId(@PathVariable Integer id) {
        return clienteRepository.findById(id)
                .map(cliente -> ResponseEntity.ok(cliente))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/nome/{nome}")
    public ResponseEntity<?> listaPorNome(@PathVariable String nome) {
        return clienteRepository.findByNomeIgnoreCase(nome)
                .map(cliente -> ResponseEntity.ok(cliente))
                .orElse(ResponseEntity.notFound().build());
    }

    /** Altera só nome, e-mail e telefone; saldoDevedor e compraFiado do corpo são ignorados. */
    @PutMapping("/{id}")
    public ResponseEntity<?> atualizar(@PathVariable Integer id, @Valid @RequestBody ClienteRequestDTO cliente) {
        return clienteRepository.findById(id)
                .map(clienteExistente -> {
                    clienteExistente.setNome(cliente.nome());
                    clienteExistente.setEmail(cliente.email());
                    clienteExistente.setTelefone(cliente.telefone());

                    Cliente atualizado = clienteRepository.save(clienteExistente);
                    return ResponseEntity.ok(atualizado);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** Cadastro (vendas_registrar). saldoDevedor sempre nasce 0, mesmo que o corpo traga outro valor. */
    @PostMapping
    public ResponseEntity<?> cadastrar(@Valid @RequestBody ClienteRequestDTO dto) {
        if (dto.idCliente() != null) {
            throw new IllegalArgumentException("Não envie idCliente no cadastro; o banco gera esse campo.");
        }

        Cliente cliente = new Cliente();
        cliente.setNome(dto.nome());
        cliente.setTelefone(dto.telefone());
        cliente.setEmail(dto.email());
        cliente.setCompraFiado(Boolean.TRUE.equals(dto.compraFiado()));
        cliente.setSaldoDevedor(BigDecimal.ZERO);

        Cliente novoCliente = clienteRepository.save(cliente);

        return ResponseEntity.status(201).body(novoCliente);
    }

    /** Exclusão (vendas_cancelar): 409 com saldo devedor ou histórico de vendas/recebimentos. */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deletar(@PathVariable Integer id) {
        return clienteService.excluir(id)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

}