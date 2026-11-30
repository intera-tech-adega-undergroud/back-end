package com.intera.adegaunderground.config;

import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.entity.Permissao;
import com.intera.adegaunderground.entity.PermissaoCodigo;
import com.intera.adegaunderground.repository.FuncionarioRepository;
import com.intera.adegaunderground.repository.PermissaoRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class PermissaoInitializer implements ApplicationRunner {

    private final PermissaoRepository permissaoRepository;
    private final FuncionarioRepository funcionarioRepository;

    public PermissaoInitializer(
            PermissaoRepository permissaoRepository,
            FuncionarioRepository funcionarioRepository
    ) {
        this.permissaoRepository = permissaoRepository;
        this.funcionarioRepository = funcionarioRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Set<String> existentes = permissaoRepository.findAll().stream()
                .map(Permissao::getPermissao)
                .collect(Collectors.toSet());

        boolean primeiraCarga = PermissaoCodigo.TODAS.stream().noneMatch(existentes::contains);

        for (String codigo : PermissaoCodigo.TODAS) {
            if (!existentes.contains(codigo)) {
                Permissao nova = new Permissao();
                nova.setPermissao(codigo);
                permissaoRepository.save(nova);
            }
        }

        // "Alterar preço" nasceu separada de "cadastrar produto". Só na primeira criação do código,
        // quem já cadastrava produtos mantém o acesso; depois disso o administrador decide por usuário.
        if (!existentes.contains(PermissaoCodigo.PRODUTOS_PRECO)) {
            Permissao preco = permissaoRepository.findByPermissaoIn(List.of(PermissaoCodigo.PRODUTOS_PRECO)).get(0);
            for (Funcionario f : funcionarioRepository.findAll()) {
                boolean cadastra = f.getPermissoes().stream()
                        .anyMatch(p -> PermissaoCodigo.PRODUTOS_CRIAR.equals(p.getPermissao()));
                if (cadastra) {
                    f.getPermissoes().add(preco);
                }
            }
        }

        // Contas anteriores ao controle de permissões mantêm o acesso total, mas só na carga inicial
        // (quando nenhum código existia). Depois disso, quem está sem permissões continua sem acesso
        // até um administrador conceder; senão, perder todas as permissões viraria "administrador" no restart.
        if (primeiraCarga) {
            List<Permissao> conhecidas = permissaoRepository.findByPermissaoIn(PermissaoCodigo.TODAS);
            for (Funcionario legado : funcionarioRepository.findSemPermissoesConhecidas(PermissaoCodigo.TODAS)) {
                legado.getPermissoes().addAll(conhecidas);
            }
        }
    }
}
