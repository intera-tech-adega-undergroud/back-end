package com.intera.adegaunderground.controller;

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

    @GetMapping("/reposicao")
    public List<ReposicaoProdutoDTO> reposicao() {
        return dashboardService.reposicao();
    }
}
