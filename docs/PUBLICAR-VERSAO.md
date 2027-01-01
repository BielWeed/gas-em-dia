# Publicar uma versão

O APK é assinado neste computador, com a pasta `Documents\GasEmDia-Release`. Nenhuma chave vai para o GitHub, nem como segredo do
repositório. Publicar exige o ok do dono, a cada versão.

Chave pública que está dentro dos aparelhos: a de `$ChavePublica` em `scripts/canal-atualizacao.ps1`, igual a
`chave-atualizacao.pub` da pasta. Trocar essa chave depois da primeira venda deixa os celulares sem atualização.

Assinatura do aplicativo (SHA-256 do certificado), sempre a mesma:
`927e8e025d42df3030f4ede1fa3c59c37a2e656506b0d4b650a1ed23d295ccfe`

## Passos

1. Suba `versionCode` e `versionName` em `android-app/build.gradle.kts`, envie e espere o CI verde e a revisão nesse commit.
2. Monte do zero, com a árvore limpa nesse commit:

   ```powershell
   $env:GAS_EM_DIA_RELEASE_DIR = "$env:USERPROFILE\Documents\GasEmDia-Release"
   ```

   ```powershell
   .\gradlew.bat --no-daemon clean :android-app:assembleRelease
   ```

3. Copie `android-app-release.apk` e `output-metadata.json` de `android-app\build\outputs\apk\release` para uma pasta sem espaço no
   caminho, como `C:\rt\gas\v1.0.1`. Ensaie esse mesmo arquivo: instalar por cima da versão no ar, com dados e ativação, e conferir
   que nada se perdeu. Não monte de novo depois do ensaio.
4. Crie a Release `v<versão>` no commit conferido, só com o `android-app-release.apk` ensaiado. Baixe de volta e compare o SHA-256.
5. Assine e envie o canal, um comando de cada vez:

   ```powershell
   .\scripts\canal-atualizacao.ps1 -Passo assinar -Modo publicar -Versao 1.0.1 -Pasta C:\rt\gas\v1.0.1
   ```

   ```powershell
   .\scripts\canal-atualizacao.ps1 -Passo enviar -Modo publicar -Versao 1.0.1 -Pasta C:\rt\gas\v1.0.1
   ```

6. Confira no ar: o manifesto em `https://raw.githubusercontent.com/BielWeed/gas-em-dia/canal-atualizacao/manifest.json` (demora até
   5 minutos) e o SHA-256 do APK baixado da Release. Depois atualize um celular pela tela do aplicativo.

## Só na primeira versão (1.0.0)

Ainda não existe canal, e o script do passo 5 precisa de um. No lugar do passo 5, assine com `--primeira`:

```powershell
.\gradlew.bat --no-daemon :license-tool:run "--args=atualizacao-manifesto --primeira --apk C:/rt/gas/v1.0.0/android-app-release.apk --metadata C:/rt/gas/v1.0.0/output-metadata.json --url https://github.com/BielWeed/gas-em-dia/releases/download/v1.0.0/android-app-release.apk --dias 120 --chave-publica <a de chave-atualizacao.pub> --saida C:/rt/gas/v1.0.0/manifest.json --pasta C:/Users/<usuario>/Documents/GasEmDia-Release"
```

Crie então o ramo `canal-atualizacao`, sem histórico e só com o `manifest.json` na raiz. Da 1.0.1 em diante, `--primeira` não se usa.

## Quem tem o aplicativo de teste

O de teste tem outra assinatura: o Android não instala o de venda por cima. A troca é salvar a cópia de segurança, **conferir que o
arquivo está na pasta Downloads**, desinstalar, instalar o de venda e restaurar. Desinstalar apaga tudo o que não estiver na cópia.
A ativação não vem junto, e o código do aparelho muda com a assinatura: é preciso gerar um código de ativação novo.

## Retirar uma versão ruim

- **R0.** Apague a Release da versão ruim.
- **R1.** Use `-Modo retirar` com a versão boa anterior, primeiro `-Passo assinar` e depois `-Passo enviar`.

O canal exige um carimbo mais novo, então `git revert` no ramo do canal não funciona. Quem já instalou a ruim precisa de uma versão
nova, com número maior.

## O manifesto vence em 120 dias

Sem versão nova nesse prazo, use `-Modo reassinar` com a versão que está no ar.
