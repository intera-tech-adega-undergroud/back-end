package com.intera.adegaunderground.controller;

import com.intera.adegaunderground.dto.MaisVendidosDashboardDTO;
import com.intera.adegaunderground.dto.RankingVendedoresDashboardDTO;
import com.intera.adegaunderground.dto.ReposicaoProdutoDTO;
import com.intera.adegaunderground.dto.ResumoVendasDashboardDTO;
import com.intera.adegaunderground.service.DashboardService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * Dashboard (item 12, D-G opção 1). Os endpoints antigos em EventoController (vendas-mes, faturamento-dia,
 * ranking-funcionarios, grafico-dashboard) continuam como estão. Permissões em SecurityConfig.
 */
@RestController
@RequestMapping("/eventos/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/resumo")
    public ResumoVendasDashboardDTO resumo(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim,
            @RequestParam(required = false) String escopo,
            @RequestParam(required = false) Integer idCaixa) {
        return dashboardService.resumoVendas(dataInicio, dataFim, escopo, idCaixa);
    }

    /** Mais vendidos no período/escopo do resumo (mesma permissão e posse); limite 1..50, padrão 10. */
    @GetMapping("/mais-vendidos")
    public MaisVendidosDashboardDTO maisVendidos(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim,
            @RequestParam(required = false) String escopo,
            @RequestParam(required = false) Integer idCaixa,
            @RequestParam(required = false) Integer limite) {
        return dashboardService.maisVendidos(dataInicio, dataFim, escopo, idCaixa, limite);
    }

    /** Ranking por vendedor, só escopo LOJA; limite 1..50 (padrão 10); ordem FATURAMENTO (padrão) ou QUANTIDADE. */
    @GetMapping("/ranking-vendedores")
    public RankingVendedoresDashboardDTO rankingVendedores(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim,
            @RequestParam(required = false) String escopo,
            @RequestParam(required = false) Integer idCaixa,
            @RequestParam(required = false) Integer limite,
            @RequestParam(required = false) String ordem) {
        return dashboardService.rankingVendedores(dataInicio, dataFim, escopo, idCaixa, limite, ordem);
    }

    @GetMapping("/reposicao")
    public List<ReposicaoProdutoDTO> reposicao() {
        return dashboardService.reposicao();
    }
}
