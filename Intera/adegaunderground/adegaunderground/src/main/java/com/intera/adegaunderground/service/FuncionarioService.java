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
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class FuncionarioService {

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
        Set<String> solicitadas = dto.permissoes().stream()
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        for (String codigo : solicitadas) {
            if (!PermissaoCodigo.TODAS.contains(codigo)) {
                throw new IllegalArgumentException("Permissão inválida: " + codigo);
            }
        }

        Funcionario criador = buscarUsuarioLogado(emailCriador);
        exigirPermissoesDoUsuarioLogado(criador, solicitadas);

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
        novo.setAtivo(true);

        try {
            return funcionarioRepository.saveAndFlush(novo);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail ou CPF já cadastrado");
        }
    }

    @Transactional(readOnly = true)
    public List<FuncionarioDetalheDTO> listar() {
        return funcionarioRepository.findAll().stream()
                .map(f -> FuncionarioDetalheDTO.from(f, nomesDasPermissoes(f)))
                .toList();
    }

    @Transactional(readOnly = true)
    public FuncionarioDetalheDTO buscarPorId(Integer id) {
        Funcionario funcionario = buscarFuncionario(id);
        return FuncionarioDetalheDTO.from(funcionario, nomesDasPermissoes(funcionario));
    }

    @Transactional
    public Funcionario atualizar(Integer id, FuncionarioEdicaoDTO dto, String emailEditor) {
        Funcionario alvo = buscarFuncionario(id);
        Funcionario editor = buscarUsuarioLogado(emailEditor);
        Set<String> solicitadas = normalizarPermissoes(dto.permissoes());
        exigirPermissoesDoUsuarioLogado(editor, solicitadas);

        String email = dto.email().trim().toLowerCase(Locale.ROOT);
        if (funcionarioRepository.existsByEmailAndIdFuncionarioNot(email, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
        }

        alvo.setNomeUsuario(dto.nome().trim() + " " + dto.sobrenome().trim());
        alvo.setEmail(email);
        alvo.setCelular(dto.celular().replaceAll("\\D", ""));
        alvo.setPermissoes(new HashSet<>(permissaoRepository.findByPermissaoIn(solicitadas)));

        try {
            return funcionarioRepository.saveAndFlush(alvo);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
        }
    }

    @Transactional
    public Funcionario alterarStatus(Integer id, boolean ativo, String emailEditor) {
        Funcionario alvo = buscarFuncionario(id);
        Funcionario editor = buscarUsuarioLogado(emailEditor);

        if (!ativo && editor.getIdFuncionario().equals(alvo.getIdFuncionario())) {
            throw new IllegalArgumentException("Você não pode desativar a própria conta");
        }

        alvo.setAtivo(ativo);
        return funcionarioRepository.save(alvo);
    }

    public Optional<Funcionario> autenticar(String email, String senha) {
        if (email == null || senha == null) {
            return Optional.empty();
        }

        return funcionarioRepository.findByEmail(email.trim())
                .filter(Funcionario::isAtivo)
                .filter(f -> senhaConfere(senha, f.getSenhaCripto()));
    }

    private Funcionario buscarFuncionario(Integer id) {
        return funcionarioRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Funcionário não encontrado"));
    }

    private Funcionario buscarUsuarioLogado(String email) {
        return funcionarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso negado"));
    }

    // Impede que o usuário conceda mais acesso do que ele mesmo possui.
    private void exigirPermissoesDoUsuarioLogado(Funcionario usuario, Set<String> solicitadas) {
        Set<String> doUsuario = usuario.getPermissoes().stream()
                .map(Permissao::getPermissao)
                .collect(Collectors.toSet());
        if (!doUsuario.containsAll(solicitadas)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Você não pode conceder permissões que não possui"
            );
        }
    }

    private Set<String> normalizarPermissoes(List<String> permissoes) {
        Set<String> solicitadas = permissoes.stream()
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        for (String codigo : solicitadas) {
            if (!PermissaoCodigo.TODAS.contains(codigo)) {
                throw new IllegalArgumentException("Permissão inválida: " + codigo);
            }
        }
        return solicitadas;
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
