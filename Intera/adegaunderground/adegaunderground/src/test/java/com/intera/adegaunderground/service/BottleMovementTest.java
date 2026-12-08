package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.MovimentoVolumeDTO;
import com.intera.adegaunderground.dto.SaidaVolumeRequestDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.MovimentoVolume;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.StatusBebida;
import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import com.intera.adegaunderground.entity.TipoMovimentoVolume;
import com.intera.adegaunderground.entity.TipoSaidaVolume;
import com.intera.adegaunderground.entity.UnidadeBebida;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.MovimentoVolumeRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import com.intera.adegaunderground.repository.UnidadeBebidaRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * Garrafa fora da venda: amostra e perda de ml (D-H), ajuste pelo PUT e exclusão (D-I), consulta dos movimentos.
 * Cenário do roadmap: garrafa de 1000 ml, venda de 100 ml e amostra de 30 ml terminam em 870 ml.
 */
class BottleMovementTest {
    private UnidadeBebidaRepository bottles;
    private MovimentoVolumeRepository volume;
    private MovimentacaoEstoqueService ledger;
    private ProdutoRepository products;
    private FuncionarioRepository employees;
    private EstoqueNotifier notifier;
    private UnidadeBebidaService service;
    private Funcionario joao;

    @BeforeEach
    void setUp() {
        bottles = mock(UnidadeBebidaRepository.class);
        volume = mock(MovimentoVolumeRepository.class);
        ledger = mock(MovimentacaoEstoqueService.class);
        products = mock(ProdutoRepository.class);
        employees = mock(FuncionarioRepository.class);
        notifier = mock(EstoqueNotifier.class);
        service = new UnidadeBebidaService(bottles, volume, ledger, products, employees, notifier);
        joao = new Funcionario();
        joao.setIdFuncionario(4);
        joao.setNomeUsuario("João Victor");
        joao.setEmail("joao@adega.com");
        when(employees.findByEmail("joao@adega.com")).thenReturn(Optional.of(joao));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("joao@adega.com", null, List.of()));
        when(bottles.save(any(UnidadeBebida.class))).thenAnswer(i -> i.getArgument(0));
        // O livro devolve o movimento como seria gravado.
        when(ledger.registrarVolume(any(), any(), anyInt(), anyInt(), any(), any(), any(), any())).thenAnswer(i -> {
            MovimentoVolume m = new MovimentoVolume();
            m.setIdUnidadeBebida(((UnidadeBebida) i.getArgument(0)).getIdUnidadeBebida());
            m.setTipo(i.getArgument(1));
            m.setMlDelta(i.getArgument(2));
            m.setMlAnterior(i.getArgument(3));
            m.setMlPosterior((Integer) i.getArgument(3) + (Integer) i.getArgument(2));
            m.setIdFuncionario(i.getArgument(6));
            m.setMotivo(i.getArgument(7));
            return m;
        });
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private UnidadeBebida bottle(int id, int mlInicial, int mlAtual, StatusBebida status) {
        Produto p = new Produto();
        p.setIdProduto(20);
        p.setQtdUnidade(5);
        p.setQtdMinimo(2);
        when(bottles.findIdProduto(id)).thenReturn(Optional.of(20));
        when(products.findParaMovimentar(20)).thenReturn(Optional.of(p));
        UnidadeBebida u = new UnidadeBebida();
        u.setIdUnidadeBebida(id);
        u.setMlInicial(mlInicial);
        u.setMlAtual(mlAtual);
        u.setStatus(status);
        u.setProduto(p);
        when(bottles.findParaMovimentar(id)).thenReturn(Optional.of(u));
        when(bottles.existsById(id)).thenReturn(true);
        return u;
    }

    // ---- D-H: amostra e perda ----

    @Test
    void sampleAfterADoseSaleLeaves870MlAndRecordsTheExitWithTheUser() {
        UnidadeBebida u = bottle(1, 1000, 900, StatusBebida.ABERTO); // 1000 ml - venda de 100 ml

        MovimentoVolumeDTO m = service.registrarSaida(1, new SaidaVolumeRequestDTO(TipoSaidaVolume.AMOSTRA, 30, " degustação "));

        assertEquals(870, u.getMlAtual());
        assertEquals(StatusBebida.ABERTO, u.getStatus());
        verify(ledger).registrarVolume(u, TipoMovimentoVolume.AMOSTRA, -30, 900, null, null, 4, "degustação");
        assertEquals("AMOSTRA", m.tipo());
        assertEquals(-30, m.mlDelta());
        assertEquals(900, m.mlAnterior());
        assertEquals(870, m.mlPosterior());
        assertEquals(4, m.idFuncionario());
        assertEquals("João Victor", m.funcionario());
        verify(bottles).save(u);
    }

    @Test
    void lossIsRecordedAsPerdaAndSeparateFromSamples() {
        UnidadeBebida u = bottle(2, 1000, 500, StatusBebida.ABERTO);

        service.registrarSaida(2, new SaidaVolumeRequestDTO(TipoSaidaVolume.PERDA, 50, "derramou"));

        verify(ledger).registrarVolume(u, TipoMovimentoVolume.PERDA, -50, 500, null, null, 4, "derramou");
        assertEquals(450, u.getMlAtual());
    }

    @Test
    void exitThatEmptiesTheBottleMarksItAsEsgotada() {
        UnidadeBebida u = bottle(3, 1000, 40, StatusBebida.ABERTO);

        service.registrarSaida(3, new SaidaVolumeRequestDTO(TipoSaidaVolume.PERDA, 40, "fim da garrafa"));

        assertEquals(0, u.getMlAtual());
        assertEquals(StatusBebida.ESGOTADA, u.getStatus());
        assertNotNull(u.getEsgotadaEm());
    }

    @Test
    void exitLargerThanTheAvailableVolumeIsAConflictAndChangesNothing() {
        UnidadeBebida u = bottle(4, 1000, 20, StatusBebida.ABERTO);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrarSaida(4, new SaidaVolumeRequestDTO(TipoSaidaVolume.AMOSTRA, 30, "x")));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals(20, u.getMlAtual());
        verify(bottles, never()).save(any());
        verifyNoInteractions(ledger);
    }

    @Test
    void emptyBottlesDoNotAcceptExits() {
        bottle(6, 1000, 0, StatusBebida.ESGOTADA);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrarSaida(6, new SaidaVolumeRequestDTO(TipoSaidaVolume.AMOSTRA, 10, "x")));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        verifyNoInteractions(ledger);
        verify(products, never()).save(any());
    }

    // ---- D-M: saída em garrafa lacrada abre a garrafa como a venda ----

    @Test
    void exitOnASealedBottleOpensItTakesOneUnitAndThenRecordsTheExit() {
        UnidadeBebida u = bottle(5, 1000, 1000, StatusBebida.FECHADO);
        Produto p = u.getProduto();

        MovimentoVolumeDTO m = service.registrarSaida(5, new SaidaVolumeRequestDTO(TipoSaidaVolume.PERDA, 30, "quebrou o lacre"));

        assertEquals(StatusBebida.ABERTO, u.getStatus());
        assertNotNull(u.getAbertaEm());
        assertEquals(970, u.getMlAtual());
        assertEquals(4, p.getQtdUnidade());
        InOrder order = inOrder(products, bottles, ledger);
        order.verify(products).findParaMovimentar(20);
        order.verify(bottles).findParaMovimentar(5);
        order.verify(ledger).registrarEstoque(p, TipoMovimentoEstoque.ABERTURA_GARRAFA, -1, 5, null, 4);
        order.verify(ledger).registrarVolume(u, TipoMovimentoVolume.ABERTURA, 0, 1000, null, null, 4);
        order.verify(ledger).registrarVolume(u, TipoMovimentoVolume.PERDA, -30, 1000, null, null, 4, "quebrou o lacre");
        verify(products).save(p);
        assertEquals("PERDA", m.tipo());
        assertEquals(970, m.mlPosterior());
        verifyNoInteractions(notifier); // 4 unidades, acima do mínimo 2
    }

    @Test
    void openingASealedBottleThatLeavesTheProductAtTheMinimumNotifiesTheObservers() {
        UnidadeBebida u = bottle(5, 1000, 1000, StatusBebida.FECHADO);
        u.getProduto().setQtdUnidade(3);

        service.registrarSaida(5, new SaidaVolumeRequestDTO(TipoSaidaVolume.AMOSTRA, 10, "degustação"));

        assertEquals(2, u.getProduto().getQtdUnidade());
        verify(notifier).notificarObservers(u.getProduto());
    }

    @Test
    void openingIsAllowedEvenWithoutUnitsInStockBecauseNegativeStockIsAllowed() {
        UnidadeBebida u = bottle(5, 1000, 1000, StatusBebida.FECHADO);
        u.getProduto().setQtdUnidade(0);

        service.registrarSaida(5, new SaidaVolumeRequestDTO(TipoSaidaVolume.AMOSTRA, 10, "degustação"));

        assertEquals(-1, u.getProduto().getQtdUnidade());
        verify(ledger).registrarEstoque(u.getProduto(), TipoMovimentoEstoque.ABERTURA_GARRAFA, -1, 0, null, 4);
    }

    @Test
    void exitOfTheWholeSealedBottleOpensAndExhaustsIt() {
        UnidadeBebida u = bottle(5, 750, 750, StatusBebida.FECHADO);

        service.registrarSaida(5, new SaidaVolumeRequestDTO(TipoSaidaVolume.PERDA, 750, "garrafa quebrou"));

        assertEquals(0, u.getMlAtual());
        assertEquals(StatusBebida.ESGOTADA, u.getStatus());
        assertNotNull(u.getEsgotadaEm());
        assertEquals(4, u.getProduto().getQtdUnidade());
        verify(ledger).registrarVolume(u, TipoMovimentoVolume.ABERTURA, 0, 750, null, null, 4);
    }

    @Test
    void sealedBottleWithoutCurrentVolumeUsesTheInitialOne() {
        UnidadeBebida u = bottle(5, 1000, 0, StatusBebida.FECHADO);
        u.setMlAtual(null);

        service.registrarSaida(5, new SaidaVolumeRequestDTO(TipoSaidaVolume.AMOSTRA, 100, "x"));

        assertEquals(900, u.getMlAtual());
        verify(ledger).registrarVolume(u, TipoMovimentoVolume.ABERTURA, 0, 1000, null, null, 4);
    }

    @Test
    void exitAboveTheSealedBottleVolumeIsAConflictAndDoesNotOpenIt() {
        UnidadeBebida u = bottle(5, 1000, 1000, StatusBebida.FECHADO);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrarSaida(5, new SaidaVolumeRequestDTO(TipoSaidaVolume.PERDA, 1001, "x")));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals(StatusBebida.FECHADO, u.getStatus());
        assertNull(u.getAbertaEm());
        assertEquals(1000, u.getMlAtual());
        assertEquals(5, u.getProduto().getQtdUnidade());
        verify(bottles, never()).save(any());
        verify(products, never()).save(any());
        verifyNoInteractions(ledger, notifier);
    }

    @Test
    void sealedBottleWithoutProductCannotBeOpened() {
        UnidadeBebida u = bottle(5, 1000, 1000, StatusBebida.FECHADO);
        u.setProduto(null);
        when(bottles.findIdProduto(5)).thenReturn(Optional.empty());

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrarSaida(5, new SaidaVolumeRequestDTO(TipoSaidaVolume.PERDA, 10, "x")));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals(StatusBebida.FECHADO, u.getStatus());
        verifyNoInteractions(ledger);
    }

    @Test
    void sealedBottleWhoseProductChangedAfterTheProductLockIsAConflict() {
        UnidadeBebida u = bottle(5, 1000, 1000, StatusBebida.FECHADO);
        Produto other = new Produto();
        other.setIdProduto(21);
        u.setProduto(other); // o PUT trocou o produto entre a leitura do id e a trava da garrafa

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrarSaida(5, new SaidaVolumeRequestDTO(TipoSaidaVolume.PERDA, 10, "x")));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        verify(bottles, never()).save(any());
        verifyNoInteractions(ledger);
    }

    @Test
    void exitOnAnOpenBottleAlsoLocksTheProductFirstAndDoesNotTouchItsStock() {
        UnidadeBebida u = bottle(1, 1000, 900, StatusBebida.ABERTO);

        service.registrarSaida(1, new SaidaVolumeRequestDTO(TipoSaidaVolume.AMOSTRA, 30, "x"));

        InOrder order = inOrder(products, bottles);
        order.verify(products).findParaMovimentar(20);
        order.verify(bottles).findParaMovimentar(1);
        assertEquals(5, u.getProduto().getQtdUnidade());
        verify(products, never()).save(any());
        verify(ledger, never()).registrarEstoque(any(), any(), anyInt(), anyInt(), any(), any());
    }

    @Test
    void exitOnAnUnknownBottleIsNotFound() {
        when(bottles.findIdProduto(99)).thenReturn(Optional.empty());
        when(bottles.findParaMovimentar(99)).thenReturn(Optional.empty());

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.registrarSaida(99, new SaidaVolumeRequestDTO(TipoSaidaVolume.PERDA, 10, "x")));
        assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode());
    }

    // ---- Consulta dos movimentos ----

    private static MovimentoVolume movement(int id, TipoMovimentoVolume type, int delta, int before, Integer employee) {
        MovimentoVolume m = new MovimentoVolume();
        m.setIdUnidadeBebida(1);
        m.setTipo(type);
        m.setMlDelta(delta);
        m.setMlAnterior(before);
        m.setMlPosterior(before + delta);
        m.setIdFuncionario(employee);
        org.springframework.test.util.ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    @Test
    void movementsComeMostRecentFirstWithTheEmployeeNamesLoadedInOneQuery() {
        bottle(1, 1000, 870, StatusBebida.ABERTO);
        when(volume.findByIdUnidadeBebidaOrderByIdDesc(1)).thenReturn(List.of(
                movement(3, TipoMovimentoVolume.AMOSTRA, -30, 900, 4),
                movement(2, TipoMovimentoVolume.VENDA, -100, 1000, 4),
                movement(1, TipoMovimentoVolume.ABERTURA, 0, 1000, null)));
        when(employees.findAllById(List.of(4))).thenReturn(List.of(joao));

        List<MovimentoVolumeDTO> list = service.movimentos(1);

        assertEquals(List.of(3, 2, 1), list.stream().map(MovimentoVolumeDTO::id).toList());
        assertEquals(List.of("AMOSTRA", "VENDA", "ABERTURA"), list.stream().map(MovimentoVolumeDTO::tipo).toList());
        assertEquals("João Victor", list.get(0).funcionario());
        assertNull(list.get(2).funcionario());
        assertEquals(870, list.get(0).mlPosterior());
        verify(employees, times(1)).findAllById(any());
    }

    @Test
    void movementsOfAnUnknownBottleAreNotFound() {
        when(bottles.existsById(99)).thenReturn(false);

        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> service.movimentos(99)).getStatusCode());
    }

    // ---- D-I: PUT grava a diferença de ml como AJUSTE; DELETE com movimentos = 409 ----

    private UnidadeBebida body(int mlInicial, int mlAtual, StatusBebida status) {
        Produto p = new Produto();
        p.setIdProduto(20);
        when(products.findById(20)).thenReturn(Optional.of(p));
        UnidadeBebida b = new UnidadeBebida();
        b.setMlInicial(mlInicial);
        b.setMlAtual(mlAtual);
        b.setStatus(status);
        b.setProduto(p);
        return b;
    }

    @Test
    void putThatChangesTheVolumeRecordsTheDifferenceAsAnAdjustmentWithTheUser() {
        UnidadeBebida u = bottle(1, 1000, 870, StatusBebida.ABERTO);

        service.atualizar(1, body(1000, 850, StatusBebida.ABERTO));

        assertEquals(850, u.getMlAtual());
        verify(ledger).registrarVolume(u, TipoMovimentoVolume.AJUSTE, -20, 870, null, null, 4,
                UnidadeBebidaService.MOTIVO_AJUSTE_PADRAO);
    }

    @Test
    void putUsesTheReasonSentInTheBodyTrimmed() {
        UnidadeBebida u = bottle(1, 1000, 870, StatusBebida.ABERTO);
        UnidadeBebida b = body(1000, 860, StatusBebida.ABERTO);
        b.setMotivo("  contagem do fechamento ");

        service.atualizar(1, b);

        verify(ledger).registrarVolume(u, TipoMovimentoVolume.AJUSTE, -10, 870, null, null, 4, "contagem do fechamento");
    }

    @Test
    void putWithABlankReasonUsesTheDefaultText() {
        UnidadeBebida u = bottle(1, 1000, 870, StatusBebida.ABERTO);
        UnidadeBebida b = body(1000, 800, StatusBebida.ABERTO);
        b.setMotivo("   ");

        service.atualizar(1, b);

        verify(ledger).registrarVolume(u, TipoMovimentoVolume.AJUSTE, -70, 870, null, null, 4,
                "Ajuste manual de mlAtual");
    }

    @Test
    void putCanAlsoRaiseTheVolume() {
        UnidadeBebida u = bottle(1, 1000, 500, StatusBebida.ABERTO);

        service.atualizar(1, body(1000, 600, StatusBebida.ABERTO));

        verify(ledger).registrarVolume(u, TipoMovimentoVolume.AJUSTE, 100, 500, null, null, 4,
                UnidadeBebidaService.MOTIVO_AJUSTE_PADRAO);
    }

    @Test
    void putWithoutVolumeChangeRecordsNoMovement() {
        UnidadeBebida u = bottle(1, 1000, 870, StatusBebida.ABERTO);

        service.atualizar(1, body(1000, 870, StatusBebida.FECHADO));

        assertEquals(StatusBebida.FECHADO, u.getStatus());
        verify(ledger, never()).registrarVolume(any(), any(), anyInt(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void putOnAnUnknownBottleIsNotFound() {
        when(bottles.findParaMovimentar(99)).thenReturn(Optional.empty());

        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> service.atualizar(99, body(1000, 10, StatusBebida.ABERTO))).getStatusCode());
        verify(bottles, never()).save(any());
    }

    @Test
    void bottleWithMovementsCannotBeDeleted() {
        bottle(1, 1000, 870, StatusBebida.ABERTO);
        when(volume.existsByIdUnidadeBebida(1)).thenReturn(true);

        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> service.excluir(1)).getStatusCode());
        verify(bottles, never()).deleteById(anyInt());
    }

    @Test
    void bottleWithoutMovementsIsDeleted() {
        bottle(2, 1000, 1000, StatusBebida.FECHADO);
        when(volume.existsByIdUnidadeBebida(2)).thenReturn(false);

        service.excluir(2);

        verify(bottles).deleteById(2);
    }

    @Test
    void deletingAnUnknownBottleIsNotFound() {
        when(bottles.existsById(99)).thenReturn(false);

        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> service.excluir(99)).getStatusCode());
        verify(bottles, never()).deleteById(eq(99));
        verify(volume, never()).existsByIdUnidadeBebida(isNull());
    }
}
