package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.ResumoPerdasDTO;
import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import com.intera.adegaunderground.entity.TipoMovimentoVolume;
import com.intera.adegaunderground.repository.MovimentoEstoqueRepository;
import com.intera.adegaunderground.repository.MovimentoVolumeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** GET /estoque/perdas/resumo: soma PERDA e AMOSTRA dos dois livros e conta movimentos (com e sem custo). */
class LossSummaryTest {
    private MovimentoEstoqueRepository stock;
    private MovimentoVolumeRepository volume;
    private ResumoPerdasService service;

    @BeforeEach
    void setUp() {
        stock = mock(MovimentoEstoqueRepository.class);
        volume = mock(MovimentoVolumeRepository.class);
        service = new ResumoPerdasService(stock, volume);
        when(stock.resumoPorTipo(anyCollection(), any(), any())).thenReturn(List.of());
        when(volume.resumoPorTipo(anyCollection(), any(), any())).thenReturn(List.of());
    }

    private static List<Object[]> rows(Object[]... rows) {
        return new ArrayList<>(List.of(rows));
    }

    @Test
    void sumsBothLedgersAndCountsMovementsWithAndWithoutCost() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 8, 0, 0);
        when(stock.resumoPorTipo(List.of(TipoMovimentoEstoque.PERDA, TipoMovimentoEstoque.AMOSTRA), start, end))
                .thenReturn(rows(new Object[]{TipoMovimentoEstoque.PERDA, new BigDecimal("22.05"), 4L, 3L},
                        new Object[]{TipoMovimentoEstoque.AMOSTRA, new BigDecimal("2.50"), 1L, 1L}));
        when(volume.resumoPorTipo(List.of(TipoMovimentoVolume.PERDA, TipoMovimentoVolume.AMOSTRA), start, end))
                .thenReturn(rows(new Object[]{TipoMovimentoVolume.PERDA, new BigDecimal("9.20"), 3L, 2L},
                        new Object[]{TipoMovimentoVolume.AMOSTRA, null, 2L, 0L}));

        ResumoPerdasDTO r = service.resumo(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7));

        assertEquals(LocalDate.of(2026, 12, 1), r.dataInicio());
        assertEquals(LocalDate.of(2026, 12, 7), r.dataFim());
        assertEquals(new BigDecimal("33.75"), r.total());
        assertEquals(10, r.registros());
        assertEquals(6, r.registrosComCusto());
        assertEquals(List.of(
                new ResumoPerdasDTO.PorTipo("PERDA", new BigDecimal("31.25"), 7, 5),
                new ResumoPerdasDTO.PorTipo("AMOSTRA", new BigDecimal("2.50"), 3, 1)), r.porTipo());
    }

    @Test
    void emptyPeriodGivesZerosAndBothTypes() {
        ResumoPerdasDTO r = service.resumo(null, null);

        assertEquals(new BigDecimal("0.00"), r.total());
        assertEquals(0, r.registros());
        assertEquals(0, r.registrosComCusto());
        assertEquals(List.of(
                new ResumoPerdasDTO.PorTipo("PERDA", new BigDecimal("0.00"), 0, 0),
                new ResumoPerdasDTO.PorTipo("AMOSTRA", new BigDecimal("0.00"), 0, 0)), r.porTipo());
        // Sem datas: sem limites na consulta.
        verify(stock).resumoPorTipo(anyCollection(), isNull(), isNull());
        verify(volume).resumoPorTipo(anyCollection(), isNull(), isNull());
    }

    @Test
    void onlyLossAndSampleTypesAreAskedFor() {
        service.resumo(LocalDate.of(2026, 12, 1), null);

        verify(stock).resumoPorTipo(List.of(TipoMovimentoEstoque.PERDA, TipoMovimentoEstoque.AMOSTRA),
                LocalDateTime.of(2026, 12, 1, 0, 0), null);
        verify(volume).resumoPorTipo(List.of(TipoMovimentoVolume.PERDA, TipoMovimentoVolume.AMOSTRA),
                LocalDateTime.of(2026, 12, 1, 0, 0), null);
    }

    @Test
    void invalidPeriodIsABadRequest() {
        assertThrows(IllegalArgumentException.class,
                () -> service.resumo(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 1)));
        assertThrows(IllegalArgumentException.class, () -> service.resumo(null, LocalDate.MAX));
        verifyNoInteractions(stock, volume);
    }
}
