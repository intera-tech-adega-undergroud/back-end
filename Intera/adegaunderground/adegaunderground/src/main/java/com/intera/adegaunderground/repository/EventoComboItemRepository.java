package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.EventoComboItem;
import com.intera.adegaunderground.entity.EventoComboItemPK;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EventoComboItemRepository extends JpaRepository<EventoComboItem, EventoComboItemPK> {

    /** Composição dos combos gravada na venda (PK começa por id_evento). */
    List<EventoComboItem> findByIdEvento(Integer idEvento);
}
