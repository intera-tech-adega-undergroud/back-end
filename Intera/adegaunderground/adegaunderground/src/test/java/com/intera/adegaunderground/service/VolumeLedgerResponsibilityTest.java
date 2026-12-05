package com.intera.adegaunderground.service;

import com.intera.adegaunderground.entity.MovimentoVolume;
import com.intera.adegaunderground.entity.TipoMovimentoVolume;
import com.intera.adegaunderground.entity.UnidadeBebida;
import com.intera.adegaunderground.repository.MovimentoVolumeRepository;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Migration 015 (CHECK chk_movimento_volume_responsavel): PERDA, AMOSTRA e AJUSTE em movimento_volume exigem
 * id_funcionario e motivo não vazio. Este teste falha se algum caminho do back-end gravar esses tipos sem eles:
 * a regra fica na entidade (@PrePersist/@PreUpdate, vale para qualquer gravação via JPA) e no único ponto de
 * gravação do livro (MovimentacaoEstoqueService.registrarVolume), e nenhum outro código pode gravar o livro.
 */
class VolumeLedgerResponsibilityTest {
    private MovimentoVolumeRepository repository;
    private MovimentacaoEstoqueService ledger;
    private UnidadeBebida bottle;

    @BeforeEach
    void setUp() {
        repository = mock(MovimentoVolumeRepository.class);
        when(repository.save(any(MovimentoVolume.class))).thenAnswer(i -> i.getArgument(0));
        ledger = new MovimentacaoEstoqueService();
        ReflectionTestUtils.setField(ledger, "volumeRepository", repository);
        bottle = new UnidadeBebida();
        bottle.setIdUnidadeBebida(1);
    }

    @Test
    void theRuleCoversExactlyTheTypesOfMigration015() {
        assertEquals(Set.of(TipoMovimentoVolume.PERDA, TipoMovimentoVolume.AMOSTRA, TipoMovimentoVolume.AJUSTE),
                MovimentoVolume.EXIGEM_RESPONSAVEL);
    }

    @ParameterizedTest
    @EnumSource(value = TipoMovimentoVolume.class, names = {"PERDA", "AMOSTRA", "AJUSTE"})
    void typesThatNeedAResponsibleAreRejectedWithoutEmployeeOrReason(TipoMovimentoVolume type) {
        int delta = type == TipoMovimentoVolume.AJUSTE ? 10 : -10;
        for (Object[] missing : List.of(new Object[]{null, "motivo"}, new Object[]{4, null},
                new Object[]{4, ""}, new Object[]{4, "   "})) {
            assertThrows(IllegalStateException.class, () -> ledger.registrarVolume(bottle, type, delta, 100,
                    null, null, (Integer) missing[0], (String) missing[1]), type + " sem " + java.util.Arrays.toString(missing));
        }
        // A versão sem motivo do registrarVolume também não pode gravar esses tipos.
        assertThrows(IllegalStateException.class, () -> ledger.registrarVolume(bottle, type, delta, 100, null, null, 4));
        verify(repository, never()).save(any());

        assertNotNull(ledger.registrarVolume(bottle, type, delta, 100, null, null, 4, "contagem"));
        verify(repository).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = TipoMovimentoVolume.class, names = {"ABERTURA", "VENDA", "CANCELAMENTO"})
    void saleOpeningAndCancellationKeepWorkingWithoutAReason(TipoMovimentoVolume type) {
        int delta = switch (type) {
            case ABERTURA -> 0;
            case VENDA -> -50;
            default -> 50;
        };
        assertDoesNotThrow(() -> ledger.registrarVolume(bottle, type, delta, 100, 20, 9, 4));
        assertDoesNotThrow(() -> ledger.registrarVolume(bottle, type, delta, 100, 20, 9, null));
    }

    @Test
    void theEntityChecksTheRuleOnEveryJpaInsertAndUpdate() throws Exception {
        Method check = MovimentoVolume.class.getMethod("exigirResponsavel");
        assertNotNull(check.getAnnotation(PrePersist.class), "a regra precisa rodar antes de todo INSERT");
        assertNotNull(check.getAnnotation(PreUpdate.class), "a regra precisa rodar antes de todo UPDATE");

        MovimentoVolume m = new MovimentoVolume();
        m.setTipo(TipoMovimentoVolume.AJUSTE);
        m.setIdFuncionario(4);
        assertThrows(IllegalStateException.class, m::exigirResponsavel);
        m.setMotivo("Ajuste manual de mlAtual");
        assertDoesNotThrow(m::exigirResponsavel);
    }

    /** Só o MovimentacaoEstoqueService cria e grava movimentos de volume (grep no código de produção). */
    @Test
    void onlyTheLedgerServiceWritesVolumeMovements() throws IOException {
        Path main = Path.of("src/main/java");
        Pattern writes = Pattern.compile("new MovimentoVolume\\(|(?i:movimentoVolumeRepository|volumeRepository)\\s*\\.\\s*(save|saveAll|saveAndFlush)\\(");
        try (Stream<Path> files = Files.walk(main)) {
            List<String> offenders = files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.endsWith(Path.of("service", "MovimentacaoEstoqueService.java")))
                    .filter(p -> {
                        try {
                            return writes.matcher(Files.readString(p)).find();
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    })
                    .map(Path::toString).toList();
            assertEquals(List.of(), offenders, "grave movimento_volume só por MovimentacaoEstoqueService.registrarVolume");
        }
    }
}
