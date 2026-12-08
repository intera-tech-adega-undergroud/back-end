package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.repository.ClienteRepository;
import com.intera.adegaunderground.repository.EventoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

/** Exclusão de cliente sem perder histórico nem estourar FK (409 em vez de 500). */
@Service
public class ClienteService {

    private static final Logger logger = LoggerFactory.getLogger(ClienteService.class);

    private final ClienteRepository clienteRepository;
    private final EventoRepository eventoRepository;

    public ClienteService(ClienteRepository clienteRepository, EventoRepository eventoRepository) {
        this.clienteRepository = clienteRepository;
        this.eventoRepository = eventoRepository;
    }

    /**
     * Exclui o cliente; false se não existe (o controller mantém o 404 de antes). Recusa com 409 se há saldo devedor
     * ou qualquer evento (venda, recebimento) do cliente. O cliente fica travado (FOR UPDATE) durante a checagem,
     * a mesma trava da venda fiado, para nenhuma venda entrar entre a checagem e a exclusão.
     */
    @Transactional
    public boolean excluir(Integer idCliente) {
        Optional<Cliente> encontrado = clienteRepository.findParaMovimentar(idCliente);
        if (encontrado.isEmpty()) {
            return false;
        }
        Cliente cliente = encontrado.get();
        if (cliente.getSaldoDevedor() != null && cliente.getSaldoDevedor().signum() != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Este cliente tem saldo devedor e não pode ser excluído. Quite o saldo antes.");
        }
        if (eventoRepository.existsByCliente_IdCliente(idCliente)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Este cliente tem vendas ou recebimentos registrados e não pode ser excluído: o histórico é preservado.");
        }
        clienteRepository.delete(cliente);
        logger.info("cliente_excluido idCliente={}", idCliente);
        return true;
    }
}
