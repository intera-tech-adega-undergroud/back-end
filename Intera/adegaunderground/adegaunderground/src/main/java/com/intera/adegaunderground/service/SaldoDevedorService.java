package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.Cliente;
import com.intera.adegaunderground.repository.ClienteRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Abate fiado do saldo devedor do cliente ao cancelar uma venda ou reembolsar em fiado (decisão D-F, opção 1).
 *
 * <p>LIMITAÇÃO: o pagamento de fiado não registra a qual venda se refere, então a dívida é tratada como um valor
 * único. A regra é "o saldo devedor atual cobre o valor a abater"; se não cobre, parte desse fiado já foi paga
 * e a operação é recusada (409). Evolução prevista (opção 3): tabelas de pagamento de fiado com a venda quitada.
 *
 * <p>Trava o cliente (FOR UPDATE). Chame por último na transação, depois de produtos e garrafas, como a venda,
 * que grava o saldo no fim; assim a ordem das travas é a mesma e não há deadlock.
 */
@Service
public class SaldoDevedorService {

    private final EntityManager entityManager;
    private final ClienteRepository clienteRepository;

    public SaldoDevedorService(EntityManager entityManager, ClienteRepository clienteRepository) {
        this.entityManager = entityManager;
        this.clienteRepository = clienteRepository;
    }

    /** Abate {@code valor} do saldo devedor do cliente; 409 se o saldo atual não cobrir o valor. */
    @Transactional
    public Cliente abater(Integer idCliente, BigDecimal valor, String operacao) {
        BigDecimal abatimento = valor.setScale(2, RoundingMode.HALF_UP);
        Cliente cliente = entityManager.find(Cliente.class, idCliente, LockModeType.PESSIMISTIC_WRITE);
        if (cliente == null) {
            throw new IllegalStateException("Cliente da venda não encontrado: " + idCliente);
        }
        BigDecimal saldo = cliente.getSaldoDevedor() == null ? BigDecimal.ZERO : cliente.getSaldoDevedor();
        if (abatimento.compareTo(saldo) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Não é possível " + operacao + ": o saldo devedor"
                    + " do cliente (R$ " + saldo.setScale(2, RoundingMode.HALF_UP) + ") é menor que o fiado a abater (R$ "
                    + abatimento + "). Parte desse fiado já foi paga.");
        }
        cliente.setSaldoDevedor(saldo.subtract(abatimento));
        return clienteRepository.save(cliente);
    }
}
