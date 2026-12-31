#!/usr/bin/env bash
# Baixa as imagens Android do Robolectric antes dos testes, com novas tentativas (so o CI usa).
# Em 30/12/2026 o Maven Central respondeu 429 (pedidos demais) no meio dos testes e 32 deles cairam sem defeito nenhum.
# As versoes sao as do Robolectric 4.14.1 para os SDKs que os testes pedem. Faltou alguma aqui: o proprio teste baixa.
set -Eeuo pipefail
BASE=org/robolectric/android-all-instrumented
MAVEN="${HOME}/.m2/repository/${BASE}"
for V in 8.0.0_r4-robolectric-r1-i7 8.1.0-robolectric-4611349-i7 9-robolectric-4913185-2-i7 \
  11-robolectric-6757853-i7 13-robolectric-9030017-i7 14-robolectric-10818077-i7 15-robolectric-12650502-i7; do
  mkdir -p "$MAVEN/$V"
  for EXT in pom pom.sha512 jar jar.sha512; do
    ARQ="android-all-instrumented-$V.$EXT"
    if [ -s "$MAVEN/$V/$ARQ" ]; then continue; fi
    curl --fail --silent --show-error --location --retry 8 --retry-all-errors --retry-delay 20 --max-time 300 \
      --output "$MAVEN/$V/$ARQ.parte" "https://repo1.maven.org/maven2/$BASE/$V/$ARQ"
    mv "$MAVEN/$V/$ARQ.parte" "$MAVEN/$V/$ARQ"
  done
  # Arquivo cortado ou trocado nao entra: a soma tem de bater com a publicada.
  echo "$(cut -c1-128 "$MAVEN/$V/android-all-instrumented-$V.jar.sha512")  $MAVEN/$V/android-all-instrumented-$V.jar" | sha512sum --check --quiet
done
