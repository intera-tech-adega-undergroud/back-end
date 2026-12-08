package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.RedefinirSenhaDTO;
import com.intera.adegaunderground.dto.TrocarSenhaDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.PermissaoRepository;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Troca da própria senha com o encoder real (BCrypt) e a mesma política da redefinição. */
class OwnPasswordChangeTest {
    private FuncionarioRepository repo;
    private FuncionarioService service;
    private Funcionario joao;

    @BeforeEach
    void setUp() {
        repo = mock(FuncionarioRepository.class);
        PasswordEncoder encoder = new BCryptPasswordEncoder(4);
        service = new FuncionarioService(repo, mock(PermissaoRepository.class), encoder);
        joao = new Funcionario();
        joao.setIdFuncionario(2);
        joao.setEmail("joao@adega.com");
        joao.setAtivo(true);
        joao.setPermissoes(new HashSet<>());
        joao.setSenhaCripto(encoder.encode("Antiga@123"));
        when(repo.findByEmail("joao@adega.com")).thenReturn(Optional.of(joao));
        when(repo.saveAndFlush(any(Funcionario.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void wrongCurrentPasswordIsRejected() {
        String before = joao.getSenhaCripto();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.trocarPropriaSenha("joao@adega.com", "Errada@123", "Nova@1234"));
        assertEquals("Senha atual incorreta.", e.getMessage());
        assertEquals(before, joao.getSenhaCripto());
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void newPasswordEqualToCurrentIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.trocarPropriaSenha("joao@adega.com", "Antiga@123", "Antiga@123"));
        assertEquals("A nova senha deve ser diferente da senha atual.", e.getMessage());
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void successStoresBcryptAndLoginUsesTheNewPassword() {
        service.trocarPropriaSenha("joao@adega.com", "Antiga@123", "Nova@1234");

        verify(repo).saveAndFlush(joao);
        assertTrue(joao.getSenhaCripto().startsWith("$2"));
        assertFalse(joao.getSenhaCripto().contains("Nova@1234"));
        assertTrue(service.autenticar("joao@adega.com", "Nova@1234").isPresent());
        assertTrue(service.autenticar("joao@adega.com", "Antiga@123").isEmpty());
    }

    @Test
    void legacyPlainTextCurrentPasswordIsAcceptedLikeTheLogin() {
        joao.setSenhaCripto("Antiga@123");
        service.trocarPropriaSenha("joao@adega.com", "Antiga@123", "Nova@1234");
        assertTrue(service.autenticar("joao@adega.com", "Nova@1234").isPresent());
    }

    @Test
    void unknownUserIsForbidden() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.trocarPropriaSenha("outro@adega.com", "Antiga@123", "Nova@1234"));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
    }

    @Test
    void sameValidationPolicyAsTheReset() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        for (String candidate : new String[]{"", "Curta@1", "semmaiuscula@1", "SemNumero@", "SemEspecial1",
                "A1@" + "x".repeat(70), "Nova@1234"}) {
            assertEquals(messages(validator.validate(new RedefinirSenhaDTO(candidate))),
                    messages(validator.validate(new TrocarSenhaDTO("Antiga@123", candidate))), candidate);
        }
        assertTrue(validator.validate(new TrocarSenhaDTO("Antiga@123", "Nova@1234")).isEmpty());
        assertFalse(validator.validate(new TrocarSenhaDTO("Antiga@123", "fraca")).isEmpty());
    }

    @Test
    void dtoDoesNotExposePasswordsInToString() {
        String text = new TrocarSenhaDTO("Antiga@123", "Nova@1234").toString();
        assertFalse(text.contains("Antiga@123"));
        assertFalse(text.contains("Nova@1234"));
    }

    private static <T> Set<String> messages(Set<ConstraintViolation<T>> violations) {
        return violations.stream().map(ConstraintViolation::getMessage).collect(Collectors.toSet());
    }
}
