package com.intera.adegaunderground.cache;

import com.intera.adegaunderground.dto.EscopoDashboardDTO;

import java.time.LocalDate;

/**
 * Chaves do cache do dashboard. Recebem só parâmetros JÁ RESOLVIDOS pelo DashboardService: período em datas
 * concretas (sem datas = hoje, resolvido antes; a chave de hoje não vale amanhã), escopo aplicado, idCaixa,
 * limite e ordem aplicados.
 * <p>
 * Sem identificador do usuário: o resultado não depende de quem chama. A única dependência do usuário é a regra de
 * posse do escopo CAIXA, conferida ANTES do cache (quem não pode ver o caixa recebe 403 sem consultar o cache); o
 * que um usuário autorizado vê para um caixa é o mesmo que qualquer outro autorizado vê.
 */
public final class DashboardCacheKeys {

    private DashboardCacheKeys() {
    }

    public static String resumo(LocalDate inicio, LocalDate fim, EscopoDashboardDTO escopo) {
        return periodo(inicio, fim) + escopo(escopo);
    }

    public static String maisVendidos(LocalDate inicio, LocalDate fim, EscopoDashboardDTO escopo, int limite) {
        return periodo(inicio, fim) + escopo(escopo) + ":limite=" + limite;
    }

    /** O ranking é sempre escopo LOJA (outro escopo dá 400 antes do cache). */
    public static String rankingVendedores(LocalDate inicio, LocalDate fim, String ordem, int limite) {
        return periodo(inicio, fim) + ":escopo=" + EscopoDashboardDTO.LOJA + ":idCaixa=-"
                + ":limite=" + limite + ":ordem=" + ordem;
    }

    private static String periodo(LocalDate inicio, LocalDate fim) {
        if (inicio == null || fim == null) {
            throw new IllegalArgumentException("O período da chave de cache precisa estar resolvido.");
        }
        return "inicio=" + inicio + ":fim=" + fim;
    }

    private static String escopo(EscopoDashboardDTO escopo) {
        return ":escopo=" + escopo.tipo() + ":idCaixa=" + (escopo.idCaixa() == null ? "-" : escopo.idCaixa());
    }
}
