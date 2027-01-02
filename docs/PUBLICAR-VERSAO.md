# Publicar uma versão do Gás em Dia

Publicar exige o ok do dono, **a cada versão**. O APK é assinado neste computador. Nenhuma chave vai para o GitHub, nem como segredo do
repositório.

| O quê | Onde |
|---|---|
| Chaves de publicação | `Documents\GasEmDia-Release`, fora do git: `release.keystore` e `keystore.properties` assinam o APK; `chave-atualizacao.pk8` assina o manifesto; `chave-atualizacao.pub` é a única parte pública. Não abrir, colar em conversa nem subir. Cópia da pasta inteira em pen drive. |
| Chave de ativação | `Documents\GasEmDia-Licencas`. Outra coisa: a publicação não mexe nela. |
| Canal | `https://raw.githubusercontent.com/BielWeed/gas-em-dia/canal-atualizacao/manifest.json` |
| APK | `https://github.com/BielWeed/gas-em-dia/releases/download/v<versão>/android-app-release.apk` |

**Valores públicos de conferência.** Se algum não bater, pare:

- certificado que assina o APK (SHA-256): `927e8e025d42df3030f4ede1fa3c59c37a2e656506b0d4b650a1ed23d295ccfe`
- chave pública do canal: a de `$ChavePublica` em `scripts\canal-atualizacao.ps1`, igual a `chave-atualizacao.pub`

O endereço do canal está gravado nos aparelhos: **não renomeie o repositório nem o torne privado**, senão as atualizações param em silêncio.

Os comandos são do Windows PowerShell 5.1, um bloco por vez, na pasta do projeto, com a árvore limpa no commit que vai ao ar.

## 0. Antes de começar

- `versionCode` maior que o do canal, CI verde e revisão aprovada nesse commit.

```powershell
$v   = '1.0.1'                        # a versao NOVA
$rel = "$env:USERPROFILE\Documents\GasEmDia-Release"
$out = "C:\rt\gas\v$v"                # pasta de trabalho, sem espaco no caminho
New-Item -ItemType Directory -Force $out | Out-Null
```

## 1. Gerar o APK assinado

```powershell
if (-not $rel -or -not $out) {
  'PARE: rode o bloco do passo 0 antes.'
} else {
  $env:GAS_EM_DIA_RELEASE_DIR = $rel
  Remove-Item Env:GAS_EM_DIA_UPDATE_MANIFEST_URL -ErrorAction SilentlyContinue   # sobra de ensaio gravaria o endereco errado
  if (Test-Path "$out\android-app-release.apk") { Remove-Item -Force "$out\android-app-release.apk" }
  if (Test-Path "$out\output-metadata.json") { Remove-Item -Force "$out\output-metadata.json" }
  .\gradlew.bat --no-daemon clean :android-app:assembleRelease
  if ($LASTEXITCODE -eq 0) {
    Copy-Item -Force android-app\build\outputs\apk\release\android-app-release.apk $out
    Copy-Item -Force android-app\build\outputs\apk\release\output-metadata.json $out
  } else {
    'PARE: o build falhou; nada foi copiado.'
  }
}
```

## 2. Conferir o APK e ensaiar

```powershell
& "$env:ANDROID_HOME\build-tools\34.0.0\apksigner.bat" verify --verbose --print-certs "$out\android-app-release.apk"
Get-FileHash "$out\android-app-release.apk" -Algorithm SHA256
```

Tem de aparecer `Verifies`, um signatário só, e o certificado da tabela acima. Com outro certificado, quem instalar nunca mais atualiza.

Ensaie **esse mesmo arquivo** por cima da versão que está no ar, com dados e ativação. Não monte de novo depois do ensaio.

## 3. Assinar o manifesto

Faça os passos 3, 4 e 5 de uma vez só: o manifesto leva a hora da assinatura. Nada é enviado aqui.

```powershell
.\scripts\canal-atualizacao.ps1 -Passo assinar -Modo publicar -Versao $v -Pasta $out
```

Na **primeira versão** ainda não existe canal: no lugar deste passo, siga "Só na primeira versão".

## 4. Criar a Release com o APK

Primeiro o APK, depois o manifesto: o contrário oferece uma atualização que não baixa.

```powershell
if (-not $v -or -not $out) {
  'PARE: rode o bloco do passo 0 antes.'
} else {
  $global:LASTEXITCODE = 1
  $saidaView = & gh release view "v$v" --repo BielWeed/gas-em-dia 2>&1
  $codigoView = $LASTEXITCODE
  if ($codigoView -eq 0) {
    "PARE: a Release v$v ja existe e NAO foi trocada. O passo 5 confere se o APK dela e o do manifesto."
  } elseif (($saidaView -join "`n") -match 'release not found|\bHTTP 404\b') {
    $global:LASTEXITCODE = 1
    gh release create "v$v" "$out\android-app-release.apk" --repo BielWeed/gas-em-dia --title "Gas em Dia $v" --notes "Versao $v"
    if ($LASTEXITCODE -ne 0) { 'PARE: a Release nao foi criada. Nao siga para o passo 5.' }
  } else {
    "PARE: nao foi possivel consultar a Release v$v (erro diferente de 404). Nada foi criado."
    $saidaView
  }
}
```

A etiqueta da Release nasce no topo do ramo principal: o commit conferido precisa estar lá antes.

## 5. Enviar o manifesto

```powershell
.\scripts\canal-atualizacao.ps1 -Passo enviar -Modo publicar -Versao $v -Pasta $out
```

Qualquer coisa fora do lugar termina em `PARE: ...` sem enviar. Se o envio for recusado, volte ao passo 3. **Nunca** use `--force`.

## 6. Conferir no ar

O GitHub guarda a cópia antiga por até uns 5 minutos.

```powershell
$assinado = "$out\manifest.json"
```

```powershell
if (-not $assinado -or -not (Test-Path $assinado)) {
  'PARE: aponte $assinado para o manifesto que foi enviado.'
} else {
  $no_ar = (Invoke-WebRequest "https://raw.githubusercontent.com/BielWeed/gas-em-dia/canal-atualizacao/manifest.json" -UseBasicParsing).Content
  if ($no_ar.Trim() -eq (Get-Content $assinado -Raw).Trim()) { 'IGUAL: o canal esta com este manifesto' } else { 'DIFERENTE: esperar o cache e repetir' }
}
```

Depois, num celular com a versão anterior: **Instalação › Atualizações › Procurar atualização**.

## Só na primeira versão (1.0.0)

**Pule o passo 1**, que montaria outro arquivo: use o APK já conferido e ensaiado, com este SHA-256 no passo 2. Se não bater, pare.

`8170060899e44b912d80b3345c5bd964cb8fe88bf5b08a2fb7a169d8a6a0b823`

Depois crie a Release (passo 4) e assine com `--primeira`. Esta forma não tem as travas do script: confira a hora do computador, a versão no
endereço e a data de validade que a ferramenta mostra.

```powershell
if (-not $v -or -not $out -or -not $rel) {
  'PARE: rode o bloco do passo 0 antes, com $v = 1.0.0.'
} else {
  $o = $out -replace '\\', '/'; $r = $rel -replace '\\', '/'; $pub = (Get-Content "$rel\chave-atualizacao.pub" -Raw).Trim()
  .\gradlew.bat --no-daemon :license-tool:run "--args=atualizacao-manifesto --primeira --apk $o/android-app-release.apk --metadata $o/output-metadata.json --url https://github.com/BielWeed/gas-em-dia/releases/download/v$v/android-app-release.apk --dias 120 --chave-publica $pub --saida $o/manifest.json --pasta $r"
}
```

Crie então o ramo `canal-atualizacao`, sem histórico e só com esse `manifest.json`:

```powershell
if (-not $out -or -not (Test-Path "$out\manifest.json")) {
  'PARE: assine o manifesto antes.'
} else {
  $novo = "$out\canal-novo"
  git init -q -b canal-atualizacao $novo
  Copy-Item "$out\manifest.json" $novo
  git -C $novo add manifest.json
  git -C $novo commit -q -m "Canal: versao $v"
  git -C $novo push https://github.com/BielWeed/gas-em-dia.git canal-atualizacao
}
```

Siga no passo 6. Faça isso **antes** de
entregar o primeiro APK: sem canal, quem toca em "Procurar atualização" lê que a internet falhou. Da 1.0.1 em diante, `--primeira` não se usa.

## Quem tem o aplicativo de teste

O de teste tem outra assinatura, e o Android não instala o de venda por cima. A troca, na ordem:

1. No de teste: **Instalação › Cópia de segurança › Fazer cópia agora**, salvando em Downloads.
2. **Só siga com a mensagem "Dados exportados no arquivo escolhido."** Se ela disser que algo ficou de fora, pare: desinstalar perderia essa parte.
3. Guarde uma segunda cópia do arquivo fora do celular.
4. Desinstale o de teste, instale o de venda e use **Restaurar cópia** com o arquivo.
5. Dê de novo as permissões e ligue o robô: ele volta pausado.

A ativação **não** volta. O código do aparelho muda junto com a assinatura: gere um código de ativação novo. Guarde esse
código: reinstalando o de venda no mesmo celular, é só colar o mesmo de novo.

## Reassinar a mesma versão

O manifesto vale até a data que a ferramenta mostrou, cerca de 119 dias. Sem versão nova nesse prazo, reassine a que está no ar, com o ok do dono:

```powershell
$v = '1.0.1'
$pasta = Join-Path $env:SystemDrive 'rt\gas\reassinatura'
.\scripts\canal-atualizacao.ps1 -Passo assinar -Modo reassinar -Versao $v -Pasta $pasta
```

```powershell
.\scripts\canal-atualizacao.ps1 -Passo enviar -Modo reassinar -Versao $v -Pasta $pasta
```

Para o passo 6: `$assinado = "$pasta\reassinar\manifest.json"`.

## Retirar uma versão ruim

Quem já instalou continua com ela: o conserto é uma versão nova, com número maior. Para os outros, ofereça de novo a anterior. **Nunca** use
`git revert` no canal: o carimbo antigo é recusado pelos aparelhos.

```powershell
$retirada = '1.0.2'                   # a ruim
$ant   = '1.0.1'                      # a boa anterior, que tem Release
$base  = Join-Path $env:SystemDrive 'rt\gas\retirada'
```

**R0.** Apague a Release da ruim, antes de tudo:

```powershell
if (-not $retirada) { 'PARE: rode o bloco de preparo da retirada.' } else { gh release delete "v$retirada" --repo BielWeed/gas-em-dia --cleanup-tag --yes }
```

**R1.** Assine:

```powershell
.\scripts\canal-atualizacao.ps1 -Passo assinar -Modo retirar -Versao $ant -Pasta $base
```

**R2.** Envie logo em seguida:

```powershell
.\scripts\canal-atualizacao.ps1 -Passo enviar -Modo retirar -Versao $ant -Pasta $base
```

**R3.** Confira com o passo 6, usando `$assinado = "$base\retirada\manifest.json"`.

## Testar o script de publicação

Depois de mexer no script ou neste roteiro. Não usa rede nem chave de verdade, e tem de terminar em `FALHAS: 0`:

```powershell
.\gradlew.bat --no-daemon :license-tool:assemble
.\scripts\testar-canal-atualizacao.ps1
```

## Se as chaves se perderem

Sem `release.keystore`, nenhum cliente atualiza sem desinstalar. Sem `chave-atualizacao.pk8`, os aparelhos deixam de receber atualização.
Nenhuma das duas pode ser refeita: a cópia em pen drive faz parte da publicação.
