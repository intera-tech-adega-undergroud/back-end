package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.ItemEvento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ItemEventoRepository extends JpaRepository<ItemEvento, Long> {

    @Query("select i from ItemEvento i join fetch i.produto left join fetch i.promocao where i.evento.idEvento = :idEvento")
    List<ItemEvento> findItensDaVenda(@Param("idEvento") Integer idEvento);
}
