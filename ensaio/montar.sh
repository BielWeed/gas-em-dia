# Tudo aqui e DESCARTAVEL: assinatura, chave de ativacao e chave de atualizacao nascem e morrem nesta execucao.
set -eo pipefail
OUT=$PWD/apk; mkdir -p $OUT/ferramenta; cd codigo; chmod +x gradlew; G="./gradlew --no-daemon --console=plain"
$G :license-tool:installDist > /dev/null; L=license-tool/build/install/license-tool/lib; cp $L/*.jar $OUT/ferramenta/; M="java -cp $OUT/ferramenta/* com.barberflow.licensetool.MainKt"
java -cp "$OUT/ferramenta/*" com.barberflow.licensetool.MainKt nova-chave gd-ensaio --pasta $OUT/cofre > /tmp/nk.txt 2>&1 || { echo "nova-chave falhou"; tail -3 /tmp/nk.txt | cut -c1-200; exit 1; }
java -cp "$OUT/ferramenta/*" com.barberflow.licensetool.MainKt nova-chave gd-ensaio --pasta $OUT/cofre-outro > /dev/null 2>&1
PUB=$(grep -oE 'MFkw[A-Za-z0-9+/=]{100,}' /tmp/nk.txt | head -1); test -n "$PUB"
R=$RUNNER_TEMP/rel; mkdir -p $R; for c in cofre-at cofre-falso; do java -cp "$OUT/ferramenta/*" com.barberflow.licensetool.MainKt atualizacao-chaves --pasta $OUT/$c > /dev/null; done; cp $OUT/cofre-at/chave-atualizacao.pub $R/
keytool -genkeypair -keystore $R/release.keystore -storetype PKCS12 -alias d -keyalg RSA -keysize 2048 -validity 30 -dname CN=descartavel -storepass descartavel -keypass descartavel 2>/dev/null
printf 'storeFile=release.keystore\nstorePassword=descartavel\nkeyAlias=d\nkeyPassword=descartavel\n' > $R/keystore.properties
chaves() { printf '{"gd-ensaio":"%s"}\n' "$PUB" > android-app/licensing-keys.json; }
monta() { $G :android-app:assembleRelease; cp android-app/build/outputs/apk/release/android-app-release.apk $OUT/$1.apk; cp android-app/build/outputs/apk/release/output-metadata.json $OUT/$1.json; }
export GAS_EM_DIA_RELEASE_DIR=$R GAS_EM_DIA_UPDATE_MANIFEST_URL=https://10.0.2.2/manifest.json
chaves; git log -1 --format='venda: %h %s'; monta 1.0.0
cp modelos/revenda-pronta.json $OUT/; ls -la $OUT
