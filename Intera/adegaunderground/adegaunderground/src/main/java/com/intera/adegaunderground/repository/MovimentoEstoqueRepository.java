package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.MovimentoEstoque;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MovimentoEstoqueRepository extends JpaRepository<MovimentoEstoque, Integer> {
    List<MovimentoEstoque> findByIdEventoOrderByIdAsc(Integer idEvento);
}
