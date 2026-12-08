package com.intera.adegaunderground.config;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/** Lê o usuário da requisição atual. As permissões vêm do banco, carregadas pelo JwtFilter. */
public final class UsuarioLogado {

    private UsuarioLogado() {
    }

    public static Optional<String> email() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return Optional.ofNullable(auth.getName());
    }

    public static boolean temPermissao(String codigo) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (email().isEmpty()) {
            return false;
        }
        return auth.getAuthorities().stream().anyMatch(a -> codigo.equals(a.getAuthority()));
    }
}
