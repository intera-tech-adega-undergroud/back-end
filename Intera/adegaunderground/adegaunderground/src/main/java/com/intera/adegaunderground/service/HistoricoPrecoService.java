package com.intera.adegaunderground.service;

import com.intera.adegaunderground.dto.HistoricoPrecoDTO;
import com.intera.adegaunderground.repository.HistoricoPrecoRepository;
import com.intera.adegaunderground.repository.ProdutoRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/** Consulta do histórico de preços de um produto (item 14). As linhas são gravadas pelas triggers do banco. */
@Service
@Transactional(readOnly = true)
public class HistoricoPrecoService {

    /** Sem datas, o período padrão: hoje e os 89 dias anteriores (90 dias do calendário). */
    static final int DIAS_PADRAO = 90;

    private final HistoricoPrecoRepository historicoPrecoRepository;
    private final ProdutoRepository produtoRepository;
    private final Clock clock;

    @Autowired
    public HistoricoPrecoService(HistoricoPrecoRepository historicoPrecoRepository,
                                 ProdutoRepository produtoRepository) {
        this(historicoPrecoRepository, produtoRepository, Clock.systemDefaultZone());
    }

    HistoricoPrecoService(HistoricoPrecoRepository historicoPrecoRepository, ProdutoRepository produtoRepository,
                          Clock clock) {
        this.historicoPrecoRepository = historicoPrecoRepository;
        this.produtoRepository = produtoRepository;
        this.clock = clock;
    }

    /**
     * Alterações de preço do produto, da mais recente para a mais antiga. Período em datas do calendário com as
     * duas pontas incluídas; informe as duas datas ou nenhuma (padrão: últimos 90 dias). Produto excluído
     * (ativo=false) continua com o histórico.
     */
    public List<HistoricoPrecoDTO> listar(Integer idProduto, LocalDate dataInicio, LocalDate dataFim) {
        if ((dataInicio == null) != (dataFim == null)) {
            throw new IllegalArgumentException("Informe as duas datas (dataInicio e dataFim) ou nenhuma (últimos 90 dias).");
        }
        LocalDate fim = dataFim == null ? LocalDate.now(clock) : dataFim;
        LocalDate inicio = dataInicio == null ? fim.minusDays(DIAS_PADRAO - 1) : dataInicio;
        if (inicio.isAfter(fim)) {
            throw new IllegalArgumentException("A data inicial não pode ser depois da data final.");
        }
        if (LocalDate.MAX.equals(fim)) {
            throw new IllegalArgumentException("Data final fora do intervalo permitido.");
        }
        if (!produtoRepository.existsById(idProduto)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Produto não encontrado");
        }
        return historicoPrecoRepository.doProduto(idProduto, inicio.atStartOfDay(), fim.plusDays(1).atStartOfDay());
    }
}
