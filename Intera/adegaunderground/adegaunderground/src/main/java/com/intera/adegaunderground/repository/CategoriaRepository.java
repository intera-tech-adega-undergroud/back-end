package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Categoria;
import com.intera.adegaunderground.entity.CategoriaBebida;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoriaRepository extends JpaRepository<Categoria, Long> {

    Categoria findByCategoria (CategoriaBebida categoria);

    java.util.Optional<Categoria> findByIdCategoria(Integer idCategoria);
}
