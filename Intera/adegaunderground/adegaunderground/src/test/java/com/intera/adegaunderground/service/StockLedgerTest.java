package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.CursorPage;
import com.intera.adegaunderground.dto.MovimentoEstoqueDTO;
import com.intera.adegaunderground.dto.MovimentoEstoqueRequestDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.MovimentoEstoque;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.entity.Produto;
import com.intera.adegaunderground.entity.TipoMovimentoEstoque;
import com.intera.adegaunderground.entity.TipoMovimentoManual;
import com.intera.adegaunderground.observer.EstoqueNotifier;
import com.intera.adegaunderground.pagination.CursorCodec;
import com.intera.adegaunderground.repository.CursorQueryRepository;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.MovimentoEstoqueLinha;
import com.intera.adegaunderground.repository.MovimentoEstoqueRepository;
import com.intera.adegaunderground.repository.MovimentoVolumeRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * D-R (entrada, saldo inicial, perda, amostra e ajuste no livro movimento_estoque, com trava no produto) e
 * D-S (consulta paginada do livro).
 */
class StockLedgerTest {
    private ProdutoRepository products;
    private MovimentacaoEstoqueService ledger;
    private FuncionarioRepository employees;
    private EstoqueNotifier notifier;
    private CursorQueryRepository queries;
    private EstoqueService service;

    @BeforeEach
    void setUp() {
        products = mock(ProdutoRepository.class);
        ledger = mock(MovimentacaoEstoqueService.class);
        employees = mock(FuncionarioRepository.class);
        notifier = mock(EstoqueNotifier.class);
        queries = mock(CursorQueryRepository.class);
        service = new EstoqueService(products, ledger, employees, notifier, queries);
        Funcionario joao = new Funcionario();
        joao.setIdFuncionario(4);
        joao.setNomeUsuario("João Victor");
        joao.setEmail("joao@adega.com");
        when(employees.findByEmail("joao@adega.com")).thenReturn(Optional.of(joao));
        when(products.save(any(Produto.class))).thenAnswer(i -> i.getArgument(0));
        // O livro devolve o movimento como seria gravado.
        when(ledger.registrarEstoque(any(), any(), anyInt(), anyInt(), any(), any(), any())).thenAnswer(i -> {
            MovimentoEstoque m = new MovimentoEstoque();
            m.setIdProduto(((Produto) i.getArgument(0)).getIdProduto());
            m.setTipo(i.getArgument(1));
            m.setQuantidadeDelta(i.getArgument(2));
            m.setSaldoAnterior(i.getArgument(3));
            m.setSaldoPosterior((Integer) i.getArgument(3) + (Integer) i.getArgument(2));
            m.setIdEvento(i.getArgument(4));
            m.setIdFuncionario(i.getArgument(5));
            m.setMotivo(i.getArgument(6));
            return m;
        });
        loginWith(PermissaoCodigo.ESTOQUE_PERDAS, PermissaoCodigo.ESTOQUE_AJUSTE);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static void loginWith(String... permissions) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "joao@adega.com", null, java.util.Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList()));
    }

    private Produto product(int id, Integer qtd, Integer min) {
        Produto p = new Produto();
        p.setIdProduto(id);
        p.setNome("Heineken 600");
        p.setQtdUnidade(qtd);
        p.setQtdMinimo(min);
        when(products.findParaMovimentar(id)).thenReturn(Optional.of(p));
        return p;
    }

    // ---- Entrada ----

    @Test
    void entryLocksTheProductAndRecordsEntradaWithBalancesUserAndReason() {
        Produto p = product(7, 3, 2);

        Produto result = service.registrarEntrada(7, 12, "  NF 123  ");

        assertEquals(15, result.getQtdUnidade());
        InOrder order = inOrder(products, ledger);
        order.verify(products).findParaMovimentar(7);
        order.verify(products).save(p);
        order.verify(ledger).registrarEstoque(p, TipoMovimentoEstoque.ENTRADA, 12, 3, null, 4, "NF 123");
        verify(products, never()).findById(any());
        verifyNoInteractions(notifier);
    }

    @Test
    void entryWithoutReasonRecordsNullAndAcceptsANegativeBalance() {
        Produto p = product(7, -4, 2);

        service.registrarEntrada(7, 10, "   ");

        assertEquals(6, p.getQtdUnidade());
        verify(ledger).registrarEstoque(p, TipoMovimentoEstoque.ENTRADA, 10, -4, null, 4, null);
    }

    @Test
    void entryErrors() {
        when(products.findParaMovimentar(99)).thenReturn(Optional.empty());
        ResponseStatusException notFound = assertThrows(ResponseStatusException.class,
                () -> service.registrarEntrada(99, 1, null));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());

        product(8, null, 2);
        assertThrows(IllegalArgumentException.class, () -> service.registrarEntrada(8, 1, null));

        product(9, Integer.MAX_VALUE, 2);
        assertThrows(ArithmeticException.class, () -> service.registrarEntrada(9, 1, null));

        verify(products, never()).save(any());
        verifyNoInteractions(ledger);
    }

    // ---- Saldo inicial do cadastro ----

    @Test
    void creationWithStockRecordsTheInitialBalanceAsEntrada() {
        Produto novo = new Produto();
        novo.setQtdUnidade(24);
        when(products.save(novo)).thenAnswer(i -> {
            novo.setIdProduto(50);
            return novo;
        });

        Produto salvo = service.cadastrar(novo);

        assertEquals(50, salvo.getIdProduto());
        verify(ledger).registrarEstoque(novo, TipoMovimentoEstoque.ENTRADA, 24, 0, null, 4, "Saldo inicial");
    }

    @Test
    void creationWithZeroNegativeOrNoStockWritesNoMovement() {
        for (Integer qtd : new Integer[]{0, -3, null}) {
            Produto novo = new Produto();
            novo.setQtdUnidade(qtd);
            service.cadastrar(novo);
            verify(products).save(novo);
        }
        verifyNoInteractions(ledger);
        verify(employees, never()).findByEmail(any());
    }

    // ---- Perda, amostra e ajuste ----

    @Test
    void lossLocksTheProductRecordsTheReasonAndReturnsTheMovement() {
        Produto p = product(7, 10, 2);

        MovimentoEstoqueDTO dto = service.registrarMovimento(7,
                new MovimentoEstoqueRequestDTO(TipoMovimentoManual.PERDA, 3, "  Garrafa quebrada "));

        assertEquals(7, p.getQtdUnidade());
        InOrder order = inOrder(products, ledger);
        order.verify(products).findParaMovimentar(7);
        order.verify(products).save(p);
        order.verify(ledger).registrarEstoque(p, TipoMovimentoEstoque.PERDA, -3, 10, null, 4, "Garrafa quebrada");
        assertEquals("PERDA", dto.tipo());
        assertEquals(-3, dto.delta());
        assertEquals(10, dto.saldoAnterior());
        assertEquals(7, dto.saldoPosterior());
        assertEquals(7, dto.produto().idProduto());
        assertEquals("Heineken 600", dto.produto().nome());
        assertEquals(4, dto.responsavel().id());
        assertEquals("João Victor", dto.responsavel().nome());
        assertEquals("Garrafa quebrada", dto.motivo());
        assertNull(dto.idEvento());
        verifyNoInteractions(notifier);
    }

    @Test
    void sampleThatReachesTheMinimumNotifiesAndMayEmptyTheStock() {
        Produto p = product(7, 3, 2);

        service.registrarMovimento(7, new MovimentoEstoqueRequestDTO(TipoMovimentoManual.AMOSTRA, 3, "Degustação"));

        assertEquals(0, p.getQtdUnidade());
        verify(ledger).registrarEstoque(p, TipoMovimentoEstoque.AMOSTRA, -3, 3, null, 4, "Degustação");
        verify(notifier).notificarObservers(p);
    }

    @Test
    void exitAboveTheBalanceIsAConflictAndWritesNothing() {
        product(7, 2, 1);
        product(8, -1, 1);

        for (Object[] c : new Object[][]{
                {7, TipoMovimentoManual.PERDA, 3},
                {7, TipoMovimentoManual.AMOSTRA, 3},
                {7, TipoMovimentoManual.AJUSTE, -3},
                {8, TipoMovimentoManual.PERDA, 1},
                {8, TipoMovimentoManual.AJUSTE, -1}}) {
            ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.registrarMovimento(
                    (Integer) c[0], new MovimentoEstoqueRequestDTO((TipoMovimentoManual) c[1], (Integer) c[2], "x")));
            assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        }
        verify(products, never()).save(any());
        verifyNoInteractions(ledger, notifier);
    }

    @Test
    void adjustmentKeepsTheSignAndAPositiveOneMayLeaveANegativeBalance() {
        Produto p = product(7, 10, 2);
        service.registrarMovimento(7, new MovimentoEstoqueRequestDTO(TipoMovimentoManual.AJUSTE, -10, "Contagem"));
        assertEquals(0, p.getQtdUnidade());
        verify(ledger).registrarEstoque(p, TipoMovimentoEstoque.AJUSTE, -10, 10, null, 4, "Contagem");
        verify(notifier).notificarObservers(p);

        Produto negativo = product(8, -5, 2);
        service.registrarMovimento(8, new MovimentoEstoqueRequestDTO(TipoMovimentoManual.AJUSTE, 2, "Contagem"));
        assertEquals(-3, negativo.getQtdUnidade());
        verify(ledger).registrarEstoque(negativo, TipoMovimentoEstoque.AJUSTE, 2, -5, null, 4, "Contagem");
        verify(notifier, never()).notificarObservers(negativo);
    }

    @Test
    void invalidQuantitiesAndReasonsAreRejectedBeforeLocking() {
        for (MovimentoEstoqueRequestDTO dto : List.of(
                new MovimentoEstoqueRequestDTO(TipoMovimentoManual.PERDA, 0, "x"),
                new MovimentoEstoqueRequestDTO(TipoMovimentoManual.AMOSTRA, -2, "x"),
                new MovimentoEstoqueRequestDTO(TipoMovimentoManual.AJUSTE, 0, "x"),
                new MovimentoEstoqueRequestDTO(TipoMovimentoManual.PERDA, 1, "   "),
                new MovimentoEstoqueRequestDTO(TipoMovimentoManual.AJUSTE, 1, null))) {
            assertThrows(IllegalArgumentException.class, () -> service.registrarMovimento(7, dto));
        }
        verifyNoInteractions(products, ledger);
    }

    @Test
    void eachTypeNeedsItsOwnPermission() {
        loginWith(PermissaoCodigo.ESTOQUE_AJUSTE);
        for (TipoMovimentoManual tipo : List.of(TipoMovimentoManual.PERDA, TipoMovimentoManual.AMOSTRA)) {
            ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                    () -> service.registrarMovimento(7, new MovimentoEstoqueRequestDTO(tipo, 1, "x")));
            assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        }
        loginWith(PermissaoCodigo.ESTOQUE_PERDAS);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.registrarMovimento(7, new MovimentoEstoqueRequestDTO(TipoMovimentoManual.AJUSTE, 1, "x")));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verifyNoInteractions(products, ledger);
    }

    @Test
    void movementErrorsOnTheProduct() {
        when(products.findParaMovimentar(99)).thenReturn(Optional.empty());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.registrarMovimento(99,
                new MovimentoEstoqueRequestDTO(TipoMovimentoManual.PERDA, 1, "x")));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());

        product(8, null, 2);
        assertThrows(IllegalArgumentException.class, () -> service.registrarMovimento(8,
                new MovimentoEstoqueRequestDTO(TipoMovimentoManual.AJUSTE, 1, "x")));
        verifyNoInteractions(ledger);
    }

    // ---- Regra de responsável no livro em unidades ----

    @Test
    void theUnitLedgerRequiresUserAndReasonForLossSampleAndAdjustment() {
        MovimentacaoEstoqueService real = new MovimentacaoEstoqueService();
        MovimentoEstoqueRepository repo = mock(MovimentoEstoqueRepository.class);
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        ReflectionTestUtils.setField(real, "estoqueRepository", repo);
        ReflectionTestUtils.setField(real, "volumeRepository", mock(MovimentoVolumeRepository.class));
        Produto p = new Produto();
        p.setIdProduto(7);

        for (TipoMovimentoEstoque tipo : List.of(TipoMovimentoEstoque.PERDA, TipoMovimentoEstoque.AMOSTRA,
                TipoMovimentoEstoque.AJUSTE)) {
            assertThrows(IllegalStateException.class, () -> real.registrarEstoque(p, tipo, -1, 5, null, null, "x"));
            assertThrows(IllegalStateException.class, () -> real.registrarEstoque(p, tipo, -1, 5, null, 4, " "));
            assertThrows(IllegalStateException.class, () -> real.registrarEstoque(p, tipo, -1, 5, null, 4, null));
        }
        verify(repo, never()).save(any());

        // Venda, entrada e os demais tipos continuam aceitando sem funcionário/motivo.
        real.registrarEstoque(p, TipoMovimentoEstoque.VENDA, -1, 5, 10, null);
        MovimentoEstoque ok = real.registrarEstoque(p, TipoMovimentoEstoque.PERDA, -1, 5, null, 4, "Quebra");
        assertEquals(4, ok.getSaldoPosterior());
        assertEquals("Quebra", ok.getMotivo());
        verify(repo, times(2)).save(any());
    }

    // ---- D-S: consulta do livro ----

    private static MovimentoEstoqueLinha line(int id, Integer idFuncionario) {
        return new MovimentoEstoqueLinha(id, 7, "Heineken 600", TipoMovimentoEstoque.VENDA, -2, 10, 8,
                idFuncionario, idFuncionario == null ? null : "João Victor", null, 300,
                LocalDateTime.of(2026, 12, 5, 14, 0), null);
    }

    @Test
    void listingPassesFiltersWithAHalfOpenPeriodAndPagesByCursor() {
        List<MovimentoEstoqueLinha> rows = new ArrayList<>();
        rows.add(line(30, 4));
        rows.add(line(29, null));
        rows.add(line(28, 4));
        when(queries.findStockMovementsBefore(0, 2, 7, TipoMovimentoEstoque.VENDA,
                LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 6, 0, 0), 4)).thenReturn(rows);

        CursorPage<MovimentoEstoqueDTO> page = service.listarMovimentos(null, 2, 7, " venda ",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5), 4);

        assertEquals(2, page.content().size());
        assertTrue(page.hasNext());
        assertEquals(30, page.content().get(0).id());
        assertEquals("VENDA", page.content().get(0).tipo());
        assertEquals("João Victor", page.content().get(0).responsavel().nome());
        assertNull(page.content().get(1).responsavel());
        assertEquals(300, page.content().get(1).idEvento());

        // A página seguinte começa antes do último id; o cursor só vale para os mesmos filtros.
        when(queries.findStockMovementsBefore(eq(29), eq(2), eq(7), eq(TipoMovimentoEstoque.VENDA), any(), any(),
                eq(4))).thenReturn(List.of(line(28, 4)));
        CursorPage<MovimentoEstoqueDTO> next = service.listarMovimentos(page.nextCursor(), 2, 7, "VENDA",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5), 4);
        assertFalse(next.hasNext());
        assertNull(next.nextCursor());
        assertThrows(IllegalArgumentException.class, () -> service.listarMovimentos(page.nextCursor(), 2, 8, "VENDA",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5), 4));
    }

    @Test
    void listingWithoutFiltersPassesNulls() {
        when(queries.findStockMovementsBefore(0, 20, null, null, null, null, null)).thenReturn(List.of());

        CursorPage<MovimentoEstoqueDTO> page = service.listarMovimentos(null, 20, null, "", null, null, null);

        assertTrue(page.content().isEmpty());
        verify(queries).findStockMovementsBefore(eq(0), eq(20), isNull(), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    void listingValidation() {
        String other = CursorCodec.encode(CursorCodec.scope("stock|false|"), 10);
        for (Runnable call : List.<Runnable>of(
                () -> service.listarMovimentos(null, 0, null, null, null, null, null),
                () -> service.listarMovimentos(null, 101, null, null, null, null, null),
                () -> service.listarMovimentos(null, 20, 0, null, null, null, null),
                () -> service.listarMovimentos(null, 20, null, null, null, null, -1),
                () -> service.listarMovimentos(null, 20, null, "QUEBRA", null, null, null),
                () -> service.listarMovimentos(null, 20, null, null, LocalDate.of(2026, 12, 5),
                        LocalDate.of(2026, 12, 1), null),
                () -> service.listarMovimentos(null, 20, null, null, null, LocalDate.MAX, null),
                () -> service.listarMovimentos(other, 20, null, null, null, null, null))) {
            assertThrows(IllegalArgumentException.class, call::run);
        }
        verifyNoInteractions(queries);
    }
}
