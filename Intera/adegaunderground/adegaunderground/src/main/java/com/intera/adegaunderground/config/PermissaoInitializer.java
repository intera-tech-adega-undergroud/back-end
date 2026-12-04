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

        // Códigos que nasceram separados de outros: só na primeira criação, quem já tinha o código-base
        // mantém o acesso; depois disso o administrador decide por usuário.
        herdarNaCriacao(existentes, PermissaoCodigo.PRODUTOS_PRECO, PermissaoCodigo.PRODUTOS_CRIAR);
        herdarNaCriacao(existentes, PermissaoCodigo.VENDAS_ATRIBUIR, PermissaoCodigo.VENDAS_REGISTRAR);
        herdarNaCriacao(existentes, PermissaoCodigo.CAIXA_ABRIR_FECHAR, PermissaoCodigo.USUARIOS_EDITAR);
        // Depois da linha acima: numa base nova, quem acabou de herdar caixa_abrir_fechar também herda esta.
        herdarNaCriacao(existentes, PermissaoCodigo.CAIXA_MOVIMENTAR, PermissaoCodigo.CAIXA_ABRIR_FECHAR);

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

    private void herdarNaCriacao(Set<String> existentes, String novo, String base) {
        if (existentes.contains(novo)) {
            return;
        }
        Permissao permissao = permissaoRepository.findByPermissaoIn(List.of(novo)).get(0);
        for (Funcionario f : funcionarioRepository.findAll()) {
            boolean tinhaBase = f.getPermissoes().stream().anyMatch(p -> base.equals(p.getPermissao()));
            if (tinhaBase) {
                f.getPermissoes().add(permissao);
            }
        }
    }
}
