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
}
