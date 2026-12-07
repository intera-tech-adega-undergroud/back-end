package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.ResumoPerdasDTO;
import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import com.intera.adegaunderground.entity.TipoMovimentoVolume;
import com.intera.adegaunderground.repository.MovimentoEstoqueRepository;
import com.intera.adegaunderground.repository.MovimentoVolumeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Valor em R$ das perdas e amostras (GET /estoque/perdas/resumo), pelo {@code custo_total} congelado em cada
 * movimento (migration 023). Soma os dois livros. Período com a mesma convenção de GET /estoque/movimentos:
 * datas AAAA-MM-DD opcionais, intervalo [dataInicio 00:00, dataFim + 1 dia 00:00) sobre {@code criado_em}.
 */
@Service
public class ResumoPerdasService {

    /** Tipos somados, na ordem da resposta. */
    private static final List<String> TIPOS = List.of("PERDA", "AMOSTRA");

    private final MovimentoEstoqueRepository movimentoEstoqueRepository;
    private final MovimentoVolumeRepository movimentoVolumeRepository;

    public ResumoPerdasService(MovimentoEstoqueRepository movimentoEstoqueRepository,
                               MovimentoVolumeRepository movimentoVolumeRepository) {
        this.movimentoEstoqueRepository = movimentoEstoqueRepository;
        this.movimentoVolumeRepository = movimentoVolumeRepository;
    }

    @Transactional(readOnly = true)
    public ResumoPerdasDTO resumo(LocalDate dataInicio, LocalDate dataFim) {
        if (dataInicio != null && dataFim != null && dataInicio.isAfter(dataFim)) {
            throw new IllegalArgumentException("A data inicial não pode ser depois da data final.");
        }
        if (LocalDate.MAX.equals(dataFim)) {
            throw new IllegalArgumentException("Data final fora do intervalo permitido.");
        }
        LocalDateTime start = dataInicio == null ? null : dataInicio.atStartOfDay();
        LocalDateTime end = dataFim == null ? null : dataFim.plusDays(1).atStartOfDay();

        List<Object[]> linhas = new java.util.ArrayList<>();
        linhas.addAll(movimentoEstoqueRepository.resumoPorTipo(
                List.of(TipoMovimentoEstoque.PERDA, TipoMovimentoEstoque.AMOSTRA), start, end));
        linhas.addAll(movimentoVolumeRepository.resumoPorTipo(
                List.of(TipoMovimentoVolume.PERDA, TipoMovimentoVolume.AMOSTRA), start, end));

        List<ResumoPerdasDTO.PorTipo> porTipo = TIPOS.stream().map(tipo -> somar(tipo, linhas)).toList();
        BigDecimal total = porTipo.stream().map(ResumoPerdasDTO.PorTipo::total).reduce(zero(), BigDecimal::add);
        long registros = porTipo.stream().mapToLong(ResumoPerdasDTO.PorTipo::registros).sum();
        long comCusto = porTipo.stream().mapToLong(ResumoPerdasDTO.PorTipo::registrosComCusto).sum();
        return new ResumoPerdasDTO(dataInicio, dataFim, total, registros, comCusto, porTipo);
    }

    /** Linhas [tipo, soma, registros, registrosComCusto] dos dois livros com o mesmo nome de tipo. */
    private static ResumoPerdasDTO.PorTipo somar(String tipo, List<Object[]> linhas) {
        BigDecimal total = zero();
        long registros = 0;
        long comCusto = 0;
        for (Object[] l : linhas) {
            if (!tipo.equals(((Enum<?>) l[0]).name())) {
                continue;
            }
            if (l[1] != null) {
                total = total.add((BigDecimal) l[1]);
            }
            registros += ((Number) l[2]).longValue();
            comCusto += ((Number) l[3]).longValue();
        }
        return new ResumoPerdasDTO.PorTipo(tipo, total.setScale(2, RoundingMode.HALF_UP), registros, comCusto);
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2);
    }
}
