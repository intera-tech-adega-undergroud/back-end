package com.intera.adegaunderground.repository;

import com.intera.adegaunderground.entity.Funcionario;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FuncionarioRepository extends JpaRepository<Funcionario, Integer> {

    @Query("select distinct f from Funcionario f left join fetch f.permissoes where f.email = :email")
    Optional<Funcionario> findByEmail(@Param("email") String email);

    @Query("select distinct f from Funcionario f left join fetch f.permissoes order by f.nomeUsuario")
    List<Funcionario> findAllComPermissoes();

    @Query("select distinct f from Funcionario f left join fetch f.permissoes where f.idFuncionario = :id")
    Optional<Funcionario> findDetalhadoById(@Param("id") Integer id);

    // Quantos funcionários ativos ainda têm a permissão (evita ficar sem ninguém que gerencie usuários).
    @Query("select count(distinct f) from Funcionario f join f.permissoes p " +
            "where f.ativo = true and p.permissao = :codigo")
    long contarAtivosComPermissao(@Param("codigo") String codigo);

    // Funcionários ativos que têm a permissão (ex.: quem pode ser responsável por uma venda).
    @Query("select distinct f from Funcionario f join f.permissoes p " +
            "where f.ativo = true and p.permissao = :codigo order by f.nomeUsuario")
    List<Funcionario> findAtivosComPermissao(@Param("codigo") String codigo);

    // Trava a linha do funcionário até o fim da transação (serializa operações do mesmo usuário).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from Funcionario f where f.idFuncionario = :id")
    Optional<Funcionario> findParaTravar(@Param("id") Integer id);

    boolean existsByEmail(String email);

    boolean existsByCpf(String cpf);

    // Funcionários anteriores ao controle de permissões, que ficariam sem acesso algum.
    @Query("select f from Funcionario f where not exists " +
            "(select p.idPermissao from f.permissoes p where p.permissao in :codigos)")
    List<Funcionario> findSemPermissoesConhecidas(@Param("codigos") Collection<String> codigos);
}