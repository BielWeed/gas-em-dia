# Aplicativo de conversa DE MENTIRA, so para este celular simulado: mostra a notificacao e guarda a resposta do robo.
set -e; cd ensaio/falso; B=$(ls -d $ANDROID_HOME/build-tools/* | tail -1); J=$(ls $ANDROID_HOME/platforms/android-3[4-9]/android.jar | head -1)
mkdir -p out/c; javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$J" -d out/c *.java
java -cp "$B/lib/d8.jar" com.android.tools.r8.D8 --min-api 28 --lib "$J" --output out $(find out/c -name '*.class')
$B/aapt2 link -I "$J" --manifest AndroidManifest.xml -o out/f.apk; (cd out; zip -q f.apk classes.dex); $B/zipalign -f 4 out/f.apk out/falso.apk
keytool -genkeypair -keystore out/t.jks -storepass descartavel -keypass descartavel -alias f -keyalg RSA -validity 30 -dname CN=descartavel 2>/dev/null
$B/apksigner sign --ks out/t.jks --ks-pass pass:descartavel out/falso.apk; cp out/falso.apk ../../apk/falso.apk
