package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.FuncionarioEdicaoDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PerfilAcesso;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.PermissaoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Gestão de funcionários: editar, desativar, reativar, redefinir senha e perfis. */
class EmployeeManagementTest {
    private FuncionarioRepository repo;
    private PermissaoRepository permissions;
    private PasswordEncoder encoder;
    private FuncionarioService service;
    private Funcionario admin;
    private Funcionario seller;

    @BeforeEach
    void setUp() {
        repo = mock(FuncionarioRepository.class);
        permissions = mock(PermissaoRepository.class);
        encoder = mock(PasswordEncoder.class);
        service = new FuncionarioService(repo, permissions, encoder);

        admin = employee(1, "admin@adega.com", PermissaoCodigo.TODAS);
        seller = employee(2, "vendedor@adega.com", PerfilAcesso.VENDEDOR.getPermissoes());

        when(repo.findByEmail("admin@adega.com")).thenReturn(Optional.of(admin));
        when(repo.findByEmail("vendedor@adega.com")).thenReturn(Optional.of(seller));
        when(repo.findDetalhadoById(1)).thenReturn(Optional.of(admin));
        when(repo.findDetalhadoById(2)).thenReturn(Optional.of(seller));
        when(repo.saveAndFlush(any(Funcionario.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.contarAtivosComPermissao(PermissaoCodigo.USUARIOS_EDITAR)).thenReturn(2L);
        when(permissions.findByPermissaoIn(anyCollection())).thenAnswer(i -> {
            Set<String> codes = new HashSet<>(i.<java.util.Collection<String>>getArgument(0));
            return codes.stream().map(EmployeeManagementTest::permission).toList();
        });
        when(encoder.encode(anyString())).thenAnswer(i -> "hash:" + i.getArgument(0));
    }

    private static Permissao permission(String code) {
        Permissao p = new Permissao();
        p.setPermissao(code);
        return p;
    }

    private static Funcionario employee(int id, String email, List<String> codes) {
        Funcionario f = new Funcionario();
        f.setIdFuncionario(id);
        f.setEmail(email);
        f.setNomeUsuario("Nome " + id);
        f.setPermissoes(codes.stream().map(EmployeeManagementTest::permission).collect(Collectors.toCollection(HashSet::new)));
        return f;
    }

    private static void assertStatus(HttpStatus expected, org.junit.jupiter.api.function.Executable action) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(expected, ex.getStatusCode());
    }

    @Test
    void sellerProfileIsOnlyTheOperationalPermissions() {
        assertEquals(Set.of(PermissaoCodigo.PRODUTOS_VER, PermissaoCodigo.ESTOQUE_VER,
                        PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_HISTORICO,
                        PermissaoCodigo.VENDAS_ATRIBUIR),
                new HashSet<>(PerfilAcesso.VENDEDOR.getPermissoes()));
        assertFalse(PerfilAcesso.VENDEDOR.getPermissoes().contains(PermissaoCodigo.VENDAS_DESCONTO));
        assertFalse(PerfilAcesso.VENDEDOR.getPermissoes().contains(PermissaoCodigo.PRODUTOS_PRECO));
        assertFalse(PerfilAcesso.VENDEDOR.getPermissoes().contains(PermissaoCodigo.CAIXA_ABRIR_FECHAR));
        assertEquals(PermissaoCodigo.TODAS, PerfilAcesso.ADMINISTRADOR.getPermissoes());
        assertTrue(PermissaoCodigo.TODAS.contains(PermissaoCodigo.PRODUTOS_PRECO));
    }

    @Test
    void adminEditsNamePhoneAndPermissions() {
        Funcionario edited = service.editar(2, new FuncionarioEdicaoDTO("Joao Victor", "(11) 98888-7777",
                List.of(PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_DESCONTO)), "admin@adega.com");

        assertEquals("Joao Victor", edited.getNomeUsuario());
        assertEquals("11988887777", edited.getCelular());
        assertEquals(Set.of(PermissaoCodigo.VENDAS_REGISTRAR, PermissaoCodigo.VENDAS_DESCONTO),
                edited.getPermissoes().stream().map(Permissao::getPermissao).collect(Collectors.toSet()));
    }

    @Test
    void cannotGrantPermissionsTheEditorDoesNotHave() {
        Funcionario manager = employee(3, "gerente@adega.com",
                List.of(PermissaoCodigo.USUARIOS_EDITAR, PermissaoCodigo.VENDAS_REGISTRAR));
        when(repo.findByEmail("gerente@adega.com")).thenReturn(Optional.of(manager));
        Funcionario target = employee(4, "novo@adega.com", List.of(PermissaoCodigo.VENDAS_REGISTRAR));
        when(repo.findDetalhadoById(4)).thenReturn(Optional.of(target));

        assertStatus(HttpStatus.FORBIDDEN, () -> service.editar(4, new FuncionarioEdicaoDTO("Novo", "11988887777",
                List.of(PermissaoCodigo.VENDAS_DESCONTO)), "gerente@adega.com"));
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void unknownPermissionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.editar(2,
                new FuncionarioEdicaoDTO("Joao", "11988887777", List.of("super_poder")), "admin@adega.com"));
    }

    @Test
    void cannotManageSomeoneWithMorePermissionsThanYou() {
        // O vendedor tem "redefinir senha" por engano; ainda assim não alcança o administrador.
        seller.getPermissoes().add(permission(PermissaoCodigo.USUARIOS_RESET));

        assertStatus(HttpStatus.FORBIDDEN, () -> service.redefinirSenha(1, "Nova@1234", "vendedor@adega.com"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.desativar(1, "vendedor@adega.com"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.editar(1, new FuncionarioEdicaoDTO("X", "11988887777",
                List.of(PermissaoCodigo.VENDAS_REGISTRAR)), "vendedor@adega.com"));
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void deactivateKeepsHistoryAndStampsDate() {
        Funcionario result = service.desativar(2, "admin@adega.com");

        assertFalse(result.getAtivo());
        assertNotNull(result.getDesativadoEm());
    }

    @Test
    void reactivateClearsDeactivationDate() {
        seller.setAtivo(false);
        seller.setDesativadoEm(java.time.LocalDateTime.now());

        Funcionario result = service.reativar(2, "admin@adega.com");

        assertTrue(result.getAtivo());
        assertNull(result.getDesativadoEm());
    }

    @Test
    void cannotDeactivateYourself() {
        assertStatus(HttpStatus.CONFLICT, () -> service.desativar(1, "admin@adega.com"));
    }

    @Test
    void cannotDeactivateTheLastActiveManager() {
        Funcionario otherAdmin = employee(5, "outro@adega.com", PermissaoCodigo.TODAS);
        when(repo.findDetalhadoById(5)).thenReturn(Optional.of(otherAdmin));
        when(repo.contarAtivosComPermissao(PermissaoCodigo.USUARIOS_EDITAR)).thenReturn(1L);

        assertStatus(HttpStatus.CONFLICT, () -> service.desativar(5, "admin@adega.com"));
        assertTrue(otherAdmin.getAtivo());
    }

    @Test
    void cannotRemoveManagementFromTheLastManager() {
        when(repo.contarAtivosComPermissao(PermissaoCodigo.USUARIOS_EDITAR)).thenReturn(1L);

        assertStatus(HttpStatus.CONFLICT, () -> service.editar(1, new FuncionarioEdicaoDTO("Admin", "11988887777",
                List.of(PermissaoCodigo.VENDAS_REGISTRAR)), "admin@adega.com"));
    }

    @Test
    void canRemoveManagementWhenAnotherManagerExists() {
        Funcionario result = service.editar(1, new FuncionarioEdicaoDTO("Admin", "11988887777",
                List.of(PermissaoCodigo.VENDAS_REGISTRAR)), "admin@adega.com");

        assertEquals(1, result.getPermissoes().size());
    }

    @Test
    void resetStoresOnlyTheHashOfTheTemporaryPassword() {
        service.redefinirSenha(2, "Temp@1234", "admin@adega.com");

        assertEquals("hash:Temp@1234", seller.getSenhaCripto());
        verify(encoder).encode("Temp@1234");
    }

    @Test
    void unknownEmployeeIsNotFound() {
        when(repo.findDetalhadoById(99)).thenReturn(Optional.empty());

        assertStatus(HttpStatus.NOT_FOUND, () -> service.desativar(99, "admin@adega.com"));
    }
}
