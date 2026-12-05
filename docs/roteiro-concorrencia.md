# Roteiro de teste de concorrência com MySQL real (item 5, critério de aceite)

Confere, contra o back-end rodando no MySQL 8.4 real, que as travas pessimistas (`SELECT ... FOR UPDATE`)
serializam operações simultâneas sem perder atualização. Os testes unitários (`CashRegisterConcurrencyTest` e
outros) simulam a trava em memória; este roteiro é o que valida o banco de verdade.

Três cenários:
1. Duas vendas simultâneas da **última unidade** do mesmo produto, por dois usuários.
2. **Sangria e devolução em dinheiro** simultâneas no mesmo caixa, que juntas passam do dinheiro da gaveta.
3. Duas **vendas fiado** simultâneas para o mesmo cliente.

PowerShell 7 (recomendado, tem `Start-ThreadJob`) ou Windows PowerShell 5.1 (usa `Start-Job`, mais lento para
abrir; o roteiro compensa com uma largada sincronizada).

**Sem segredos neste arquivo.** E-mails e senhas são pedidos no terminal (senha com `-AsSecureString`); os tokens
só existem em variáveis da sessão. Não cole tokens em arquivos nem no chat.

> **Atenção à regra de negócio do cenário 1.** Estoque negativo é **permitido** (a venda nunca é bloqueada por
> saldo). Portanto, com a última unidade, o resultado correto é **as duas vendas concluírem** e o saldo ir de 1 para
> **−1**, com o livro encadeado (1 → 0 → −1). O que a trava garante é que **nenhuma atualização se perde** (o erro
> seria saldo final 0, ou dois movimentos com o mesmo `saldoAnterior`). Se uma das vendas for recusada por falta
> de estoque, isso é um defeito, não o comportamento esperado.

## Pré-requisitos
- Back-end rodando com as migrations do database até a **017** aplicadas.
- Ambiente de teste (não use a base de produção: o roteiro cria vendas, sangria e devolução reais).
- Contas:
  - **vendedor A** e **vendedor B**: `vendas_registrar` (duas contas diferentes);
  - **gestor**: `caixa_movimentar` (sangria), `vendas_cancelar` (devolução), `estoque_ajuste` (preparar o saldo),
    `estoque_historico` (ler o livro) e `vendas_registrar`. Pode ser o vendedor A, se ele tiver tudo isso.
- Um **caixa aberto** (anote o id). As vendas aceitam qualquer caixa aberto, então A e B podem usar o mesmo.
- Um produto `BEBIDA_UNIDADE` ou `DIVERSOS`, ativo (anote o id).
- Um cliente que possa comprar fiado (anote o id).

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
    $r = Invoke-RestMethod -Method Post -Uri "$Api/funcionarios/login" -ContentType 'application/json; charset=utf-8' -Body $corpo
    Remove-Variable senha, corpo
    Write-Host "Logado: $($r.nome) (id $($r.id)) — permissões: $($r.permissoes -join ', ')"
    return $r.token
}

# Uma chamada à API; devolve status, corpo e horários (não para no 4xx; funciona no 5.1 e no 7).
$ChamadaAdega = {
    param([string]$Api, [string]$Metodo, [string]$Caminho, [string]$Token, [string]$Json, [datetime]$Largada)
    while ((Get-Date) -lt $Largada) { Start-Sleep -Milliseconds 2 }   # largada sincronizada
    $inicio = Get-Date
    $args2 = @{ Method = $Metodo; Uri = "$Api$Caminho"; Headers = @{ Authorization = "Bearer $Token" } }
    if ($Json) {
        $args2.ContentType = 'application/json; charset=utf-8'
        $args2.Body = [Text.Encoding]::UTF8.GetBytes($Json)
    }
    try {
        $corpo = Invoke-RestMethod @args2
        $status = if ($Metodo -eq 'Post') { 201 } else { 200 }
    } catch {
        $status = if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { -1 }
        $corpo = $_.ErrorDetails.Message
    }
    [pscustomobject]@{ Caminho = $Caminho; Status = $status; Corpo = $corpo
                       Inicio = $inicio.ToString('HH:mm:ss.fff'); Fim = (Get-Date).ToString('HH:mm:ss.fff') }
}

# Chamada isolada (preparação e conferência).
function Invoke-Adega([string]$Metodo, [string]$Caminho, [string]$Token, $Corpo) {
    $json = if ($null -ne $Corpo) { $Corpo | ConvertTo-Json -Depth 6 } else { $null }
    & $ChamadaAdega $Api $Metodo $Caminho $Token $json (Get-Date)
}

# Dispara as chamadas ao mesmo tempo (largada daqui a alguns segundos) e espera todas.
# Cada item: @{ Metodo; Caminho; Token; Corpo }.
function Invoke-Simultaneo([object[]]$Chamadas) {
    $largada = (Get-Date).AddSeconds($(if (Get-Command Start-ThreadJob -ErrorAction SilentlyContinue) { 2 } else { 8 }))
    $jobs = foreach ($c in $Chamadas) {
        $json = $c.Corpo | ConvertTo-Json -Depth 6
        $argumentos = @($Api, $c.Metodo, $c.Caminho, $c.Token, $json, $largada)
        if (Get-Command Start-ThreadJob -ErrorAction SilentlyContinue) {
            Start-ThreadJob -ScriptBlock $ChamadaAdega -ArgumentList $argumentos
        } else {
            Start-Job -ScriptBlock $ChamadaAdega -ArgumentList $argumentos
        }
    }
    $r = $jobs | Wait-Job | Receive-Job
    $jobs | Remove-Job
    $r | Format-Table Caminho, Status, Inicio, Fim -AutoSize | Out-Host
    return $r
}

function Test-Caso([string]$Caso, [bool]$Ok, [string]$Detalhe) {
    $cor = if ($Ok) { 'Green' } else { 'Red' }
    Write-Host ("[{0}] {1} — {2}" -f ($(if ($Ok) {'OK'} else {'FALHOU'})), $Caso, $Detalhe) -ForegroundColor $cor
}
```

## 1. Login e dados do teste

```powershell
$TokA      = Get-AdegaToken 'vendedor A'
$TokB      = Get-AdegaToken 'vendedor B'
$TokGestor = Get-AdegaToken 'gestor'

$IdCaixa   = [int](Read-Host 'Id do caixa ABERTO')
$IdProduto = [int](Read-Host 'Id do produto (BEBIDA_UNIDADE ou DIVERSOS)')
$IdCliente = [int](Read-Host 'Id do cliente que compra fiado')
```

## 2. Cenário 1 — duas vendas simultâneas da última unidade

Preparação: deixa o saldo do produto em exatamente 1 (AJUSTE com delta = 1 − saldo atual).

```powershell
$produto = (Invoke-Adega Get "/produtos/$IdProduto" $TokGestor).Corpo
$delta = 1 - [int]$produto.qtdUnidade
if ($delta -ne 0) {
    $aj = Invoke-Adega Post "/produtos/$IdProduto/movimentos" $TokGestor @{
        tipo = 'AJUSTE'; quantidade = $delta; motivo = 'roteiro de concorrência: saldo 1' }
    Test-Caso 'Ajuste para saldo 1' ($aj.Status -eq 201) "status $($aj.Status) $($aj.Corpo)"
}
```

> O AJUSTE não deixa o saldo ficar negativo; se o saldo atual for negativo, o delta é positivo e funciona.

Disparo: A e B vendem 1 unidade do produto ao mesmo tempo (dinheiro, à vista).

```powershell
$venda = @{ idCaixa = $IdCaixa; formaPagamento = 'DINHEIRO'; pago = $true
            itens = @(@{ idProduto = $IdProduto; quantidade = 1 }) }
$r1 = Invoke-Simultaneo @(
    @{ Metodo = 'Post'; Caminho = '/eventos/venda'; Token = $TokA; Corpo = $venda },
    @{ Metodo = 'Post'; Caminho = '/eventos/venda'; Token = $TokB; Corpo = $venda })
```

Conferência:

```powershell
$ok1 = @($r1 | Where-Object Status -eq 201).Count
Test-Caso 'As duas vendas concluíram (estoque negativo é permitido)' ($ok1 -eq 2) "201 em $ok1 de 2"

$saldo = [int](Invoke-Adega Get "/produtos/$IdProduto" $TokGestor).Corpo.qtdUnidade
Test-Caso 'Saldo final = -1 (nenhuma baixa perdida)' ($saldo -eq -1) "saldo $saldo"

$livro = (Invoke-Adega Get "/estoque/movimentos?idProduto=$IdProduto&tipo=VENDA&limit=2" $TokGestor).Corpo.content
$livro | Format-Table id, tipo, delta, saldoAnterior, saldoPosterior, idEvento, criadoEm -AutoSize
$encadeado = ($livro.Count -eq 2) -and ($livro[1].saldoAnterior -eq 1) -and ($livro[1].saldoPosterior -eq 0) `
             -and ($livro[0].saldoAnterior -eq 0) -and ($livro[0].saldoPosterior -eq -1)
Test-Caso 'Livro encadeado 1 → 0 → -1, um movimento por venda' $encadeado `
          "anteriores: $($livro.saldoAnterior -join ', ')"
```

## 3. Cenário 2 — sangria e devolução em dinheiro simultâneas no mesmo caixa

Ideia: as duas cabem sozinhas no dinheiro da gaveta, mas juntas passam dele. A trava exclusiva do caixa faz uma
esperar a outra; a segunda vê o saldo já descontado e recebe **409**.

Preparação: uma venda em dinheiro de 1 unidade (vira a venda a devolver) e cálculo do dinheiro em caixa.

```powershell
$base = Invoke-Adega Post '/eventos/venda' $TokGestor @{ idCaixa = $IdCaixa; formaPagamento = 'DINHEIRO'
          pago = $true; itens = @(@{ idProduto = $IdProduto; quantidade = 1 }) }
Test-Caso 'Venda base' ($base.Status -eq 201) "status $($base.Status)"
$IdVenda = $base.Corpo.idEvento
$ValorDev = [decimal]$base.Corpo.total

$cx = (Invoke-Adega Get "/caixas/$IdCaixa" $TokGestor).Corpo.caixa
$dinheiro = [decimal]$cx.fundoInicial + [decimal]$cx.recebimentosDinheiro + [decimal]$cx.recebimentosFiadoDinheiro `
          + [decimal]$cx.entradasAdicionais - [decimal]$cx.sangrias - [decimal]$cx.devolucoesDinheiro
$ValorSangria = $dinheiro - $ValorDev + 0.01      # sozinha cabe; somada à devolução passa 1 centavo
"Dinheiro em caixa: $dinheiro | sangria: $ValorSangria | devolução: $ValorDev"
```

> Se `$ValorSangria` sair ≤ 0 (gaveta com pouco dinheiro), faça uma entrada adicional no caixa
> (`POST /caixas/{id}/entradas`) e recalcule.

Disparo:

```powershell
$r2 = Invoke-Simultaneo @(
    @{ Metodo = 'Post'; Caminho = "/caixas/$IdCaixa/sangrias"; Token = $TokGestor
       Corpo = @{ valor = [math]::Round($ValorSangria, 2); motivo = 'roteiro de concorrência' } },
    @{ Metodo = 'Post'; Caminho = "/eventos/$IdVenda/devolucoes"; Token = $TokGestor
       Corpo = @{ motivo = 'roteiro de concorrência'; idCaixa = $IdCaixa; formaReembolso = 'DINHEIRO'
                  valorTotal = $ValorDev
                  itens = @(@{ idProduto = $IdProduto; quantidade = 1; valor = $ValorDev; retornaEstoque = $false }) } })
```

Conferência:

```powershell
$st = $r2.Status | Sort-Object
Test-Caso 'Exatamente uma concluiu e a outra recebeu 409' (($st -join ',') -eq '201,409') "status: $($st -join ', ')"

$cx = (Invoke-Adega Get "/caixas/$IdCaixa" $TokGestor).Corpo.caixa
$depois = [decimal]$cx.fundoInicial + [decimal]$cx.recebimentosDinheiro + [decimal]$cx.recebimentosFiadoDinheiro `
        + [decimal]$cx.entradasAdicionais - [decimal]$cx.sangrias - [decimal]$cx.devolucoesDinheiro
Test-Caso 'Dinheiro em caixa não ficou negativo' ($depois -ge 0) "dinheiro depois: $depois"
(Invoke-Adega Get "/caixas/$IdCaixa" $TokGestor).Corpo.movimentos | Select-Object -Last 3 |
    Format-Table id, tipo, valor, idEvento, criadoEm -AutoSize
```

Esperado nos movimentos: só **um** novo (`SANGRIA` ou `DEVOLUCAO_DINHEIRO`), conforme quem chegou primeiro.

## 4. Cenário 3 — duas vendas fiado simultâneas para o mesmo cliente

A trava do cliente (`FOR UPDATE`) faz a segunda venda esperar e somar sobre o saldo já atualizado.

```powershell
$antes = [decimal](Invoke-Adega Get "/clientes/$IdCliente" $TokA).Corpo.saldoDevedor
$fiado = @{ idCaixa = $IdCaixa; idCliente = $IdCliente; formaPagamento = 'FIADO'; pago = $false
            itens = @(@{ idProduto = $IdProduto; quantidade = 1 }) }
$r3 = Invoke-Simultaneo @(
    @{ Metodo = 'Post'; Caminho = '/eventos/venda'; Token = $TokA; Corpo = $fiado },
    @{ Metodo = 'Post'; Caminho = '/eventos/venda'; Token = $TokB; Corpo = $fiado })

$ok3 = @($r3 | Where-Object Status -eq 201)
Test-Caso 'As duas vendas fiado concluíram' ($ok3.Count -eq 2) "201 em $($ok3.Count) de 2"
$soma = ($ok3 | ForEach-Object { [decimal]$_.Corpo.total } | Measure-Object -Sum).Sum
$depois = [decimal](Invoke-Adega Get "/clientes/$IdCliente" $TokA).Corpo.saldoDevedor
Test-Caso 'Saldo devedor = antes + soma das duas vendas (nenhuma perdida)' ($depois -eq $antes + $soma) `
          "antes $antes + $soma = $($antes + $soma); veio $depois"

# Conferência pelo extrato (D-U): as duas vendas aparecem com saldo corrido encadeado.
(Invoke-Adega Get "/clientes/$IdCliente/fiado" $TokA).Corpo.linhas | Select-Object -First 2 |
    Format-Table tipo, idEvento, valor, efeito, saldoApos, dataHora -AutoSize
```

## 5. Como interpretar o resultado

| Cenário | Resultado correto | Sinal de defeito |
|---|---|---|
| 1. Última unidade | 2 × 201; saldo **−1**; dois `VENDA` no livro com `saldoAnterior` 1 e 0 | saldo 0 ou dois movimentos com o mesmo `saldoAnterior` (atualização perdida); 409/500 por "estoque" (a venda não pode ser bloqueada por saldo); 500 por `OptimisticLock`/deadlock |
| 2. Sangria × devolução | um 201 e um **409** ("maior que o dinheiro em caixa"); dinheiro ≥ 0; um só movimento novo | dois 201 (as duas leram o saldo antes da outra gravar: trava do caixa não funcionou); dinheiro negativo; 500 |
| 3. Fiado | 2 × 201; saldo = antes + soma | saldo = antes + uma venda só (atualização perdida); 500 por deadlock |

Também vale olhar:
- **Colunas `Inicio`/`Fim`** da tabela impressa: as duas chamadas devem começar quase juntas (diferença de poucos
  ms). Se uma terminou antes de a outra começar, não houve concorrência de fato — repita (no 5.1, a largada
  sincronizada costuma resolver; se não, use o PowerShell 7). Em geral, a que terminou depois levou mais tempo
  porque **esperou a trava**: é o comportamento esperado.
- **Log do back-end**: não deve haver `Deadlock found`, `Lock wait timeout exceeded` nem
  `ObjectOptimisticLockingFailureException`. Um deadlock indicaria ordem de travas diferente entre dois fluxos.
- **Repetição**: rode cada cenário de 3 a 5 vezes (no cenário 1, refaça a preparação do saldo; no 2, gere uma
  venda base nova). Um defeito de concorrência pode não aparecer em toda rodada.
- **Status −1** na tabela: o back não respondeu (fora do ar, porta errada, `$env:ADEGA_API`).

Se algum caso falhar, anote o cenário, os status, os horários e o trecho do log e registre no `ANDAMENTO.md`
(pendência 4 da lista de pendências do caixa).

## 6. Limpeza

O roteiro grava dados reais (vendas, sangria ou devolução, ajuste de estoque). Num ambiente de teste, basta
deixar; se quiser desfazer, cancele as vendas (`POST /eventos/{id}/cancelamento`, quando não houve devolução),
lance uma entrada adicional para repor a sangria e um AJUSTE para voltar o saldo do produto. Os ajustes ficam no
livro com o motivo "roteiro de concorrência".
