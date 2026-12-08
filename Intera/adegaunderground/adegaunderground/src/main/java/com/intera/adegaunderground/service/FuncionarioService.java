package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.FuncionarioCadastroDTO;
import com.intera.adegaunderground.dto.FuncionarioDetalheDTO;
import com.intera.adegaunderground.dto.FuncionarioEdicaoDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.PermissaoRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class FuncionarioService {

    /** Tamanho de tbl_funcionario.nome_usuario (VARCHAR(45)). */
    static final int TAMANHO_NOME_USUARIO = 45;

    private final FuncionarioRepository funcionarioRepository;
    private final PermissaoRepository permissaoRepository;
    private final PasswordEncoder passwordEncoder;

    public FuncionarioService(
            FuncionarioRepository funcionarioRepository,
            PermissaoRepository permissaoRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.funcionarioRepository = funcionarioRepository;
        this.permissaoRepository = permissaoRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public Funcionario cadastrar(FuncionarioCadastroDTO dto, String emailCriador) {
        Set<String> solicitadas = validarCodigos(dto.permissoes());

        Funcionario criador = funcionarioRepository.findByEmail(emailCriador)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));

        // Impede que o usuário conceda mais acesso do que ele mesmo possui.
        Set<String> doCriador = criador.getPermissoes().stream()
                .map(Permissao::getPermissao)
                .collect(Collectors.toSet());
        if (!doCriador.containsAll(solicitadas)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Você não pode conceder permissões que não possui"
            );
        }

        String email = dto.email().trim().toLowerCase(Locale.ROOT);
        String cpf = dto.cpf().replaceAll("\\D", "");
        String celular = dto.celular().replaceAll("\\D", "");

        if (funcionarioRepository.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
        }
        if (funcionarioRepository.existsByCpf(cpf)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "CPF já cadastrado");
        }

        Funcionario novo = new Funcionario();
        novo.setNomeUsuario(dto.nome().trim() + " " + dto.sobrenome().trim());
        novo.setEmail(email);
        novo.setCpf(cpf);
        novo.setCelular(celular);
        novo.setSenhaCripto(passwordEncoder.encode(dto.senha()));
        novo.setPermissoes(new HashSet<>(permissaoRepository.findByPermissaoIn(solicitadas)));

        try {
            return funcionarioRepository.saveAndFlush(novo);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail ou CPF já cadastrado");
        }
    }

    @Transactional(readOnly = true)
    public List<Funcionario> listar() {
        return funcionarioRepository.findAllComPermissoes();
    }

    /** Detalhe de um funcionário no formato do front da main (GET /funcionarios/{id}). */
    @Transactional(readOnly = true)
    public FuncionarioDetalheDTO buscarPorId(Integer id) {
        Funcionario funcionario = funcionarioRepository.findDetalhadoById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Funcionário não encontrado"));
        return FuncionarioDetalheDTO.from(funcionario, nomesDasPermissoes(funcionario));
    }

    @Transactional
    public Funcionario editar(Integer id, FuncionarioEdicaoDTO dto, String emailAtor) {
        Funcionario ator = buscarAtor(emailAtor);
        Funcionario alvo = buscarAlvoGerenciavel(id, ator);

        Set<String> solicitadas = validarCodigos(dto.permissoes());
        if (!codigosDe(ator).containsAll(solicitadas)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Você não pode conceder permissões que não possui"
            );
        }

        boolean perderiaGestao = codigosDe(alvo).contains(PermissaoCodigo.USUARIOS_EDITAR)
                && !solicitadas.contains(PermissaoCodigo.USUARIOS_EDITAR);
        if (perderiaGestao) {
            garantirOutroGestor(alvo);
        }

        alvo.setNomeUsuario(nomeCompleto(dto));
        alvo.setCelular(dto.celular().replaceAll("\\D", ""));
        alvo.setPermissoes(new HashSet<>(permissaoRepository.findByPermissaoIn(solicitadas)));
        return funcionarioRepository.saveAndFlush(alvo);
    }

    // Sobrenome opcional (contrato da main): quando vem, grava "nome sobrenome", dentro do tamanho da coluna.
    private String nomeCompleto(FuncionarioEdicaoDTO dto) {
        String nome = dto.nome().trim();
        if (dto.sobrenome() != null && !dto.sobrenome().isBlank()) {
            nome = nome + " " + dto.sobrenome().trim();
        }
        if (nome.length() > TAMANHO_NOME_USUARIO) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Nome e sobrenome juntos devem ter no máximo " + TAMANHO_NOME_USUARIO + " caracteres"
            );
        }
        return nome;
    }

    @Transactional
    public Funcionario desativar(Integer id, String emailAtor) {
        Funcionario ator = buscarAtor(emailAtor);
        Funcionario alvo = buscarAlvoGerenciavel(id, ator);

        if (alvo.getIdFuncionario().equals(ator.getIdFuncionario())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Você não pode desativar a si mesmo");
        }
        if (Boolean.FALSE.equals(alvo.getAtivo())) {
            return alvo;
        }
        if (codigosDe(alvo).contains(PermissaoCodigo.USUARIOS_EDITAR)) {
            garantirOutroGestor(alvo);
        }

        alvo.setAtivo(false);
        alvo.setDesativadoEm(LocalDateTime.now());
        return funcionarioRepository.saveAndFlush(alvo);
    }

    @Transactional
    public Funcionario reativar(Integer id, String emailAtor) {
        Funcionario ator = buscarAtor(emailAtor);
        Funcionario alvo = buscarAlvoGerenciavel(id, ator);

        alvo.setAtivo(true);
        alvo.setDesativadoEm(null);
        return funcionarioRepository.saveAndFlush(alvo);
    }

    @Transactional
    public void redefinirSenha(Integer id, String novaSenha, String emailAtor) {
        Funcionario ator = buscarAtor(emailAtor);
        Funcionario alvo = buscarAlvoGerenciavel(id, ator);

        alvo.setSenhaCripto(passwordEncoder.encode(novaSenha));
        funcionarioRepository.saveAndFlush(alvo);
    }

    /**
     * Troca da própria senha. O usuário vem do token; a senha atual é conferida como no login (senhaConfere) e a
     * nova (já validada pela PoliticaSenha) precisa ser diferente. Nada de senha ou hash vai para log ou resposta.
     */
    @Transactional
    public void trocarPropriaSenha(String emailLogado, String senhaAtual, String novaSenha) {
        Funcionario ator = buscarAtor(emailLogado);
        if (senhaAtual == null || !senhaConfere(senhaAtual, ator.getSenhaCripto())) {
            throw new IllegalArgumentException("Senha atual incorreta.");
        }
        if (senhaAtual.equals(novaSenha)) {
            throw new IllegalArgumentException("A nova senha deve ser diferente da senha atual.");
        }
        ator.setSenhaCripto(passwordEncoder.encode(novaSenha));
        funcionarioRepository.saveAndFlush(ator);
    }

    private Funcionario buscarAtor(String email) {
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }

    // Quem gerencia só alcança usuários cujo acesso cabe dentro do seu. Sem isso, um usuário com
    // "redefinir senha" poderia assumir a conta de um administrador.
    private Funcionario buscarAlvoGerenciavel(Integer id, Funcionario ator) {
        Funcionario alvo = funcionarioRepository.findDetalhadoById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Funcionário não encontrado"));
        if (!codigosDe(ator).containsAll(codigosDe(alvo))) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Você não pode gerenciar um usuário com mais permissões que você"
            );
        }
        return alvo;
    }

    private void garantirOutroGestor(Funcionario alvo) {
        boolean alvoContaComoGestor = !Boolean.FALSE.equals(alvo.getAtivo());
        long gestores = funcionarioRepository.contarAtivosComPermissao(PermissaoCodigo.USUARIOS_EDITAR);
        if (alvoContaComoGestor && gestores <= 1) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Deve existir ao menos um usuário ativo que possa gerenciar usuários"
            );
        }
    }

    private Set<String> validarCodigos(List<String> codigos) {
        Set<String> solicitadas = codigos.stream()
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        for (String codigo : solicitadas) {
            if (!PermissaoCodigo.TODAS.contains(codigo)) {
                throw new IllegalArgumentException("Permissão inválida: " + codigo);
            }
        }
        return solicitadas;
    }

    private Set<String> codigosDe(Funcionario funcionario) {
        return funcionario.getPermissoes().stream()
                .map(Permissao::getPermissao)
                .collect(Collectors.toSet());
    }

    public Optional<Funcionario> autenticar(String email, String senha) {
        if (email == null || senha == null) {
            return Optional.empty();
        }

        return funcionarioRepository.findByEmail(email.trim())
                .filter(f -> !Boolean.FALSE.equals(f.getAtivo()))
                .filter(f -> senhaConfere(senha, f.getSenhaCripto()));
    }

    public List<String> nomesDasPermissoes(Funcionario funcionario) {
        return funcionario.getPermissoes().stream()
                .map(Permissao::getPermissao)
                .sorted()
                .toList();
    }

    // Aceita senhas legadas em texto puro até que sejam redefinidas.
    private boolean senhaConfere(String informada, String armazenada) {
        if (armazenada == null) {
            return false;
        }
        if (armazenada.startsWith("$2")) {
            return passwordEncoder.matches(informada, armazenada);
        }
        return MessageDigest.isEqual(
                informada.getBytes(StandardCharsets.UTF_8),
                armazenada.getBytes(StandardCharsets.UTF_8)
        );
    }
}
