# Roteiro de teste manual — dashboard (item 12)

Testa `GET /eventos/dashboard/resumo` e `GET /eventos/dashboard/reposicao` contra o back-end rodando, no
PowerShell (Windows PowerShell 5.1 ou PowerShell 7). Contrato completo: seção "Dashboard (item 12)" do `ANDAMENTO.md`.

**Sem segredos neste arquivo.** E-mails e senhas são pedidos no terminal (a senha com `-AsSecureString`) ou lidos
de variáveis de ambiente da sessão. Os tokens só existem em variáveis da sessão do PowerShell.

## Pré-requisitos
- Back-end rodando (migrations 011 a 014 aplicadas) e pelo menos uma venda e um caixa no banco.
- Três contas para os casos de permissão:
  - **gestor**: `vendas_historico` + `caixa_abrir_fechar`;
  - **operador**: `vendas_historico` **sem** `caixa_abrir_fechar` (para o 403 de posse do caixa);
  - **estoquista**: `estoque_ver` **sem** `vendas_historico` (403 no resumo, 200 na reposição).

## 0. Funções auxiliares (cole uma vez na sessão)

```powershell
$Api = if ($env:ADEGA_API) { $env:ADEGA_API } else { 'http://localhost:8080' }

function Get-AdegaToken([string]$Perfil) {
    $email = Read-Host "E-mail do $Perfil"
    $segura = Read-Host "Senha do $Perfil" -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($segura)
    try { $senha = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
    $corpo = @{ email = $email; senhaCripto = $senha } | ConvertTo-Json
    $r = Invoke-RestMethod -Method Post -Uri "$Api/funcionarios/login" -ContentType 'application/json' -Body $corpo
    Remove-Variable senha, corpo
    Write-Host "Logado: $($r.nome) — permissões: $($r.permissoes -join ', ')"
    return $r.token
}

# Chama a API e devolve o status HTTP e o corpo, sem parar no 4xx (funciona no 5.1 e no 7).
function Invoke-Adega([string]$Caminho, [string]$Token) {
    $headers = @{}
    if ($Token) { $headers.Authorization = "Bearer $Token" }
    try {
        $corpo = Invoke-RestMethod -Uri "$Api$Caminho" -Headers $headers
        return [pscustomobject]@{ Status = 200; Corpo = $corpo }
    } catch {
        $status = if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { -1 }
        return [pscustomobject]@{ Status = $status; Corpo = $_.ErrorDetails.Message }
    }
}

function Test-Status([string]$Caso, $Resposta, [int]$Esperado) {
    $ok = $Resposta.Status -eq $Esperado
    $cor = if ($ok) { 'Green' } else { 'Red' }
    Write-Host ("[{0}] {1}: esperado {2}, veio {3}" -f ($(if ($ok) {'OK'} else {'FALHOU'})), $Caso, $Esperado, $Resposta.Status) -ForegroundColor $cor
}
```

## 1. Login

```powershell
$TokGestor     = Get-AdegaToken 'gestor'
$TokOperador   = Get-AdegaToken 'operador'
$TokEstoquista = Get-AdegaToken 'estoquista'
```

## 2. Resumo da loja, hoje

```powershell
$r = Invoke-Adega '/eventos/dashboard/resumo' $TokGestor
Test-Status 'resumo loja hoje' $r 200
$r.Corpo | Select-Object @{n='escopo';e={$_.escopo.tipo}}, dataInicio, dataFim, faturamentoLiquido,
    faturamentoBruto, devolucoes, quantidadeVendas, quantidadeItens, quantidadeCanceladas, fiado, semFormaRegistrada
$r.Corpo.formasPagamento | Format-Table forma, quantidade, valorAplicado, troco
$r.Corpo.granularidadeSerie        # HORA
$r.Corpo.serie.Count               # 24
$r.Corpo.serie | Where-Object quantidadeVendas -gt 0 | Format-Table inicio, quantidadeVendas, faturamentoLiquido
```

Conferir:
- `escopo.tipo = LOJA`, `escopo.idCaixa` vazio, `dataInicio = dataFim = hoje`.
- `faturamentoLiquido = faturamentoBruto − devolucoes`.
- Soma de `formasPagamento.valorAplicado` + `fiado` + `semFormaRegistrada` = `faturamentoBruto`:
  ```powershell
  ($r.Corpo.formasPagamento | Measure-Object valorAplicado -Sum).Sum + $r.Corpo.fiado + $r.Corpo.semFormaRegistrada
  ```
- Uma venda cancelada hoje aumenta `quantidadeCanceladas` e **não** muda o faturamento.
- Comparar `faturamentoBruto` com o antigo `GET /eventos/faturamento-dia` (`valorTotalVendido`): devem bater
  (os dois usam `CURDATE()`/hoje; se o fuso do MySQL for diferente do servidor, perto da meia-noite podem divergir).

Período de vários dias (série por dia, um ponto por dia, inclusive dias sem venda):

```powershell
$ini = (Get-Date).AddDays(-6).ToString('yyyy-MM-dd'); $fim = (Get-Date).ToString('yyyy-MM-dd')
$r = Invoke-Adega "/eventos/dashboard/resumo?dataInicio=$ini&dataFim=$fim" $TokGestor
Test-Status 'resumo 7 dias' $r 200
$r.Corpo.granularidadeSerie        # DIA
$r.Corpo.serie | Format-Table inicio, quantidadeVendas, faturamentoBruto, devolucoes, faturamentoLiquido
```

## 3. Resumo de um caixa

```powershell
$caixas = (Invoke-Adega '/caixas/paginados?limit=10' $TokGestor).Corpo.content
$caixas | Format-Table id, responsavel, status, abertoEm
$IdCaixa = Read-Host 'idCaixa para testar'

$r = Invoke-Adega "/eventos/dashboard/resumo?escopo=CAIXA&idCaixa=$IdCaixa" $TokGestor
Test-Status 'resumo caixa (gestor)' $r 200
$r.Corpo.escopo                     # tipo CAIXA, idCaixa informado
$r.Corpo | Select-Object faturamentoLiquido, faturamentoBruto, devolucoes, quantidadeVendas, quantidadeCanceladas
```

Conferir: os valores batem com `GET /caixas/{id}` (resumo do caixa) para as vendas do período; devoluções
contam no caixa **onde foram feitas**.

## 4. Reposição

```powershell
$r = Invoke-Adega '/eventos/dashboard/reposicao' $TokGestor
Test-Status 'reposição (vendas_historico)' $r 200
$r.Corpo | Format-Table idProduto, nome, categoria, saldo, minimo, gravidade

Test-Status 'reposição (estoque_ver)' (Invoke-Adega '/eventos/dashboard/reposicao' $TokEstoquista) 200
```

Conferir: só `BEBIDA_UNIDADE` e `DIVERSOS`; `saldo < 0` → CRITICAL, `= 0` → HIGH, `≤ minimo` → MEDIUM;
ordem CRITICAL → HIGH → MEDIUM; produto inativo não aparece.

## 5. Casos de erro

```powershell
$hoje = (Get-Date).ToString('yyyy-MM-dd'); $ontem = (Get-Date).AddDays(-1).ToString('yyyy-MM-dd')

# 400
Test-Status 'data fora do ISO'        (Invoke-Adega '/eventos/dashboard/resumo?dataInicio=04/12/2026&dataFim=04/12/2026' $TokGestor) 400
Test-Status 'só uma data'             (Invoke-Adega "/eventos/dashboard/resumo?dataInicio=$hoje" $TokGestor) 400
Test-Status 'início depois do fim'    (Invoke-Adega "/eventos/dashboard/resumo?dataInicio=$hoje&dataFim=$ontem" $TokGestor) 400
Test-Status 'escopo inválido'         (Invoke-Adega '/eventos/dashboard/resumo?escopo=TURNO' $TokGestor) 400
Test-Status 'CAIXA sem idCaixa'       (Invoke-Adega '/eventos/dashboard/resumo?escopo=CAIXA' $TokGestor) 400
Test-Status 'LOJA com idCaixa'        (Invoke-Adega "/eventos/dashboard/resumo?idCaixa=$IdCaixa" $TokGestor) 400
Test-Status 'idCaixa não numérico'    (Invoke-Adega '/eventos/dashboard/resumo?escopo=CAIXA&idCaixa=abc' $TokGestor) 400

# 401
Test-Status 'resumo sem token'        (Invoke-Adega '/eventos/dashboard/resumo' $null) 401
Test-Status 'reposição sem token'     (Invoke-Adega '/eventos/dashboard/reposicao' $null) 401
Test-Status 'token inválido'          (Invoke-Adega '/eventos/dashboard/resumo' 'token-invalido') 401

# 403
Test-Status 'resumo só com estoque_ver' (Invoke-Adega '/eventos/dashboard/resumo' $TokEstoquista) 403
$IdCaixaOutro = Read-Host 'idCaixa de OUTRA pessoa (não do operador)'
Test-Status 'caixa de outra pessoa'   (Invoke-Adega "/eventos/dashboard/resumo?escopo=CAIXA&idCaixa=$IdCaixaOutro" $TokOperador) 403
$IdCaixaProprio = Read-Host 'idCaixa do PRÓPRIO operador (Enter para pular)'
if ($IdCaixaProprio) {
    Test-Status 'próprio caixa (operador)' (Invoke-Adega "/eventos/dashboard/resumo?escopo=CAIXA&idCaixa=$IdCaixaProprio" $TokOperador) 200
}
Test-Status 'escopo LOJA (operador)'  (Invoke-Adega '/eventos/dashboard/resumo' $TokOperador) 200

# 404
Test-Status 'caixa inexistente'       (Invoke-Adega '/eventos/dashboard/resumo?escopo=CAIXA&idCaixa=999999' $TokGestor) 404
```

## 6. Endpoints antigos (não podem ter mudado)

```powershell
'vendas-mes','faturamento-dia','ranking-funcionarios' | ForEach-Object {
    Test-Status $_ (Invoke-Adega "/eventos/$_" $TokGestor) 200   # 204 também é aceitável se não houver vendas
}
Test-Status 'grafico-dashboard' (Invoke-Adega "/eventos/grafico-dashboard?dataInicio=$ontem&dataFim=$hoje" $TokGestor) 200
```

## Ao terminar

```powershell
Remove-Variable TokGestor, TokOperador, TokEstoquista -ErrorAction SilentlyContinue
```
