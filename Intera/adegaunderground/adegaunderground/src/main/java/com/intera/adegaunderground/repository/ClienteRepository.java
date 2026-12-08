package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Cliente;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ClienteRepository extends JpaRepository<Cliente, Integer> {

    Optional<Cliente> findByNomeIgnoreCase(String nome);

    List<Cliente> findByCompraFiadoTrue();

    /** Cliente com trava exclusiva (SELECT ... FOR UPDATE), para não perder atualização do saldo devedor. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Cliente c where c.idCliente = :id")
    Optional<Cliente> findParaMovimentar(@Param("id") Integer id);
}