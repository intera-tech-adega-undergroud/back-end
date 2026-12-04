package com.intera.adegaunderground.config;

import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.PermissaoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

/** O acesso total para contas legadas vale só na carga inicial das permissões. */
class PermissaoInitializerTest {
    private PermissaoRepository permissions;
    private FuncionarioRepository employees;
    private PermissaoInitializer initializer;
    private final List<Permissao> stored = new ArrayList<>();
    private Funcionario withoutPermissions;

    @BeforeEach
    void setUp() {
        permissions = mock(PermissaoRepository.class);
        employees = mock(FuncionarioRepository.class);
        initializer = new PermissaoInitializer(permissions, employees);

        when(permissions.findAll()).thenAnswer(i -> new ArrayList<>(stored));
        when(permissions.save(any(Permissao.class))).thenAnswer(i -> {
            Permissao p = i.getArgument(0);
            stored.add(p);
            return p;
        });
        when(permissions.findByPermissaoIn(anyCollection())).thenAnswer(i -> {
            java.util.Collection<String> codes = i.getArgument(0);
            return stored.stream().filter(p -> codes.contains(p.getPermissao())).toList();
        });

        withoutPermissions = new Funcionario();
        withoutPermissions.setPermissoes(new HashSet<>());
        when(employees.findSemPermissoesConhecidas(anyCollection())).thenReturn(List.of(withoutPermissions));
        when(employees.findAll()).thenReturn(List.of(withoutPermissions));
    }

    private static Permissao permission(String code) {
        Permissao p = new Permissao();
        p.setPermissao(code);
        return p;
    }

    @Test
    void firstLoadGivesLegacyAccountsFullAccess() {
        initializer.run(new DefaultApplicationArguments());

        assertEquals(PermissaoCodigo.TODAS.size(), stored.size());
        assertEquals(PermissaoCodigo.TODAS.size(), withoutPermissions.getPermissoes().size());
    }

    @Test
    void laterBootsDoNotRegrantAccessToAccountsWithoutPermissions() {
        PermissaoCodigo.TODAS.forEach(code -> stored.add(permission(code)));

        initializer.run(new DefaultApplicationArguments());

        assertTrue(withoutPermissions.getPermissoes().isEmpty());
        verify(employees, never()).findSemPermissoesConhecidas(anyCollection());
    }

    @Test
    void newPermissionCodesAreCreatedWithoutPromotingAnyone() {
        PermissaoCodigo.TODAS.stream()
                .filter(code -> !PermissaoCodigo.PRODUTOS_PRECO.equals(code))
                .forEach(code -> stored.add(permission(code)));

        initializer.run(new DefaultApplicationArguments());

        assertEquals(PermissaoCodigo.TODAS.size(), stored.size());
        assertTrue(withoutPermissions.getPermissoes().isEmpty());
    }

    @Test
    void priceCodeIsGrantedOnceToWhoAlreadyRegisteredProducts() {
        PermissaoCodigo.TODAS.stream()
                .filter(code -> !PermissaoCodigo.PRODUTOS_PRECO.equals(code))
                .forEach(code -> stored.add(permission(code)));
        Funcionario registrar = new Funcionario();
        registrar.setPermissoes(new HashSet<>(java.util.Set.of(permission(PermissaoCodigo.PRODUTOS_CRIAR))));
        when(employees.findAll()).thenReturn(List.of(registrar, withoutPermissions));

        initializer.run(new DefaultApplicationArguments());

        assertTrue(registrar.getPermissoes().stream().anyMatch(p -> PermissaoCodigo.PRODUTOS_PRECO.equals(p.getPermissao())));
        assertTrue(withoutPermissions.getPermissoes().isEmpty());
    }

    private static boolean has(Funcionario f, String code) {
        return f.getPermissoes().stream().anyMatch(p -> code.equals(p.getPermissao()));
    }

    @Test
    void cashMovementCodeIsGrantedOnceToWhoAlreadyOpensAndClosesTheRegister() {
        PermissaoCodigo.TODAS.stream()
                .filter(code -> !PermissaoCodigo.CAIXA_MOVIMENTAR.equals(code))
                .forEach(code -> stored.add(permission(code)));
        Funcionario cashier = new Funcionario();
        cashier.setPermissoes(new HashSet<>(java.util.Set.of(permission(PermissaoCodigo.CAIXA_ABRIR_FECHAR))));
        Funcionario seller = new Funcionario();
        seller.setPermissoes(new HashSet<>(java.util.Set.of(permission(PermissaoCodigo.VENDAS_REGISTRAR))));
        when(employees.findAll()).thenReturn(List.of(cashier, seller, withoutPermissions));

        initializer.run(new DefaultApplicationArguments());

        assertTrue(has(cashier, PermissaoCodigo.CAIXA_MOVIMENTAR));
        assertFalse(has(seller, PermissaoCodigo.CAIXA_MOVIMENTAR));
        assertTrue(withoutPermissions.getPermissoes().isEmpty());
    }

    @Test
    void whenBothCashCodesAreNewTheMovementCodeFollowsTheInheritedOpenCloseCode() {
        PermissaoCodigo.TODAS.stream()
                .filter(code -> !PermissaoCodigo.CAIXA_MOVIMENTAR.equals(code)
                        && !PermissaoCodigo.CAIXA_ABRIR_FECHAR.equals(code))
                .forEach(code -> stored.add(permission(code)));
        Funcionario manager = new Funcionario();
        manager.setPermissoes(new HashSet<>(java.util.Set.of(permission(PermissaoCodigo.USUARIOS_EDITAR))));
        when(employees.findAll()).thenReturn(List.of(manager, withoutPermissions));

        initializer.run(new DefaultApplicationArguments());

        assertTrue(has(manager, PermissaoCodigo.CAIXA_ABRIR_FECHAR));
        assertTrue(has(manager, PermissaoCodigo.CAIXA_MOVIMENTAR));
    }

    @Test
    void cashMovementIsNotRegrantedOnLaterBoots() {
        PermissaoCodigo.TODAS.forEach(code -> stored.add(permission(code)));
        Funcionario cashier = new Funcionario();
        cashier.setPermissoes(new HashSet<>(java.util.Set.of(permission(PermissaoCodigo.CAIXA_ABRIR_FECHAR))));
        when(employees.findAll()).thenReturn(List.of(cashier));

        initializer.run(new DefaultApplicationArguments());

        assertFalse(has(cashier, PermissaoCodigo.CAIXA_MOVIMENTAR));
    }
}
