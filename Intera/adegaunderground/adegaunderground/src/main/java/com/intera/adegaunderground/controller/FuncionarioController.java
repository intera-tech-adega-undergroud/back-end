package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.config.TokenService;
import com.intera.adegaunderground.dto.FuncionarioCadastroDTO;
import com.intera.adegaunderground.dto.FuncionarioDetalheDTO;
import com.intera.adegaunderground.dto.FuncionarioEdicaoDTO;
import com.intera.adegaunderground.dto.FuncionarioStatusDTO;
import com.intera.adegaunderground.dto.PerfilAcessoDTO;
import com.intera.adegaunderground.dto.RedefinirSenhaDTO;
import com.intera.adegaunderground.dto.TrocarSenhaDTO;
import com.intera.adegaunderground.entity.PerfilAcesso;
import com.intera.adegaunderground.dto.FuncionarioResponseDTO;
import com.intera.adegaunderground.dto.LoginResponseDTO;
import com.intera.adegaunderground.entity.Funcionario;
import com.intera.adegaunderground.dto.ResponsavelDTO;
import com.intera.adegaunderground.service.CaixaService;
import com.intera.adegaunderground.service.FuncionarioService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/funcionarios")
public class FuncionarioController {

    @Autowired
    private FuncionarioService funcionarioService;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private CaixaService caixaService;

    @Operation(summary = "Cadastrar um novo funcionário com suas permissões")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Funcionário cadastrado com sucesso"),
            @ApiResponse(responseCode = "400", description = "Dados inválidos"),
            @ApiResponse(responseCode = "403", description = "Sem permissão para cadastrar ou conceder as permissões"),
            @ApiResponse(responseCode = "409", description = "E-mail ou CPF já cadastrados")
    })
    @PostMapping
    public ResponseEntity<FuncionarioResponseDTO> cadastrar(
            @Valid @RequestBody FuncionarioCadastroDTO dto,
            Authentication authentication
    ) {
        Funcionario criado = funcionarioService.cadastrar(dto, authentication.getName());

        return ResponseEntity.status(201).body(paraResposta(criado));
    }

    @Operation(summary = "Listar os funcionários que podem ser responsáveis por uma venda (ativos, com vendas_registrar)")
    @GetMapping("/responsaveis")
    public ResponseEntity<List<ResponsavelDTO>> listarResponsaveis() {
        return ResponseEntity.ok(caixaService.listarResponsaveis());
    }

    @Operation(summary = "Listar funcionários (ativos e desativados) com suas permissões")
    @GetMapping
    public ResponseEntity<List<FuncionarioResponseDTO>> listar() {
        return ResponseEntity.ok(
                funcionarioService.listar().stream().map(this::paraResposta).toList()
        );
    }

    @Operation(summary = "Listar os perfis prontos (atalhos de permissões) para o cadastro")
    @GetMapping("/perfis")
    public ResponseEntity<List<PerfilAcessoDTO>> perfis() {
        return ResponseEntity.ok(
                Arrays.stream(PerfilAcesso.values())
                        .map(p -> new PerfilAcessoDTO(p.name(), p.getNome(), p.getPermissoes()))
                        .toList()
        );
    }

    // Contrato do front (main). Rotas fixas (/responsaveis, /perfis) têm precedência sobre o {id}.
    @Operation(summary = "Buscar um funcionário pelo id")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Funcionário encontrado"),
            @ApiResponse(responseCode = "404", description = "Funcionário não encontrado")
    })
    @GetMapping("/{id}")
    public ResponseEntity<FuncionarioDetalheDTO> buscarPorId(@PathVariable Integer id) {
        return ResponseEntity.ok(funcionarioService.buscarPorId(id));
    }

    @Operation(summary = "Editar nome (e sobrenome opcional), telefone e permissões de um funcionário")
    @PutMapping("/{id}")
    public ResponseEntity<FuncionarioResponseDTO> editar(
            @PathVariable Integer id,
            @Valid @RequestBody FuncionarioEdicaoDTO dto,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                paraResposta(funcionarioService.editar(id, dto, authentication.getName()))
        );
    }

    @Operation(summary = "Desativar um funcionário (o histórico é preservado)")
    @PatchMapping("/{id}/desativar")
    public ResponseEntity<FuncionarioResponseDTO> desativar(
            @PathVariable Integer id,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                paraResposta(funcionarioService.desativar(id, authentication.getName()))
        );
    }

    @Operation(summary = "Reativar um funcionário desativado")
    @PatchMapping("/{id}/reativar")
    public ResponseEntity<FuncionarioResponseDTO> reativar(
            @PathVariable Integer id,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                paraResposta(funcionarioService.reativar(id, authentication.getName()))
        );
    }

    // Contrato do front (main): {ativo} delega para desativar/reativar, com as mesmas guardas.
    @Operation(summary = "Ativar ou desativar um funcionário")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Status atualizado"),
            @ApiResponse(responseCode = "400", description = "Campo ativo ausente"),
            @ApiResponse(responseCode = "403", description = "Usuário alvo com mais permissões que você"),
            @ApiResponse(responseCode = "404", description = "Funcionário não encontrado"),
            @ApiResponse(responseCode = "409", description = "Desativar a si mesmo ou o último gestor de usuários")
    })
    @PatchMapping("/{id}/status")
    public ResponseEntity<FuncionarioDetalheDTO> alterarStatus(
            @PathVariable Integer id,
            @Valid @RequestBody FuncionarioStatusDTO dto,
            Authentication authentication
    ) {
        Funcionario alterado = dto.ativo()
                ? funcionarioService.reativar(id, authentication.getName())
                : funcionarioService.desativar(id, authentication.getName());

        return ResponseEntity.ok(
                FuncionarioDetalheDTO.from(alterado, funcionarioService.nomesDasPermissoes(alterado))
        );
    }

    @Operation(summary = "Trocar a própria senha (usuário do token; exige a senha atual)")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Senha alterada"),
            @ApiResponse(responseCode = "400", description = "Senha atual incorreta, nova senha fora da política ou igual à atual"),
            @ApiResponse(responseCode = "401", description = "Sem login")
    })
    @PatchMapping("/me/senha")
    public ResponseEntity<Void> trocarPropriaSenha(
            @Valid @RequestBody TrocarSenhaDTO dto,
            Authentication authentication
    ) {
        funcionarioService.trocarPropriaSenha(authentication.getName(), dto.senhaAtual(), dto.novaSenha());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Redefinir a senha de um funcionário (senha temporária definida pelo administrador)")
    @PatchMapping("/{id}/senha")
    public ResponseEntity<Void> redefinirSenha(
            @PathVariable Integer id,
            @Valid @RequestBody RedefinirSenhaDTO dto,
            Authentication authentication
    ) {
        funcionarioService.redefinirSenha(id, dto.novaSenha(), authentication.getName());
        return ResponseEntity.noContent().build();
    }

    private FuncionarioResponseDTO paraResposta(Funcionario f) {
        return new FuncionarioResponseDTO(
                f.getIdFuncionario(),
                f.getNomeUsuario(),
                f.getEmail(),
                f.getCelular(),
                funcionarioService.nomesDasPermissoes(f),
                !Boolean.FALSE.equals(f.getAtivo())
        );
    }

    @Operation(summary = "Realizar login do funcionário")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Login realizado com sucesso (retorna token JWT)"),
            @ApiResponse(responseCode = "401", description = "E-mail ou senha incorretos")
    })
    @PostMapping("/login")
    public ResponseEntity<LoginResponseDTO> fazerLogin(
            @RequestBody Funcionario tentativaLogin
    ) {
        Optional<Funcionario> funcionarioEncontrado =
                funcionarioService.autenticar(
                        tentativaLogin.getEmail(),
                        tentativaLogin.getSenhaCripto()
                );

        if (funcionarioEncontrado.isPresent()) {
            Funcionario funcionario = funcionarioEncontrado.get();

            return ResponseEntity.ok(
                    new LoginResponseDTO(
                            tokenService.gerarToken(funcionario),
                            funcionario.getIdFuncionario(),
                            funcionario.getNomeUsuario(),
                            "Funcionário",
                            funcionarioService.nomesDasPermissoes(funcionario)
                    )
            );
        }

        return ResponseEntity.status(401).build();
    } // Fim do método de login
}
