package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.MovimentoVolume;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MovimentoVolumeRepository extends JpaRepository<MovimentoVolume, Integer> {
    List<MovimentoVolume> findByIdEventoOrderByIdAsc(Integer idEvento);
}
