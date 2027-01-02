echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm4all.rules
sudo udevadm control --reload-rules; sudo udevadm trigger --name-match=kvm
mkdir -p "$ANDROID_AVD_HOME" saida; SM="$ANDROID_HOME/cmdline-tools/latest/bin"
yes | "$SM/sdkmanager" --licenses > /dev/null || true
"$SM/sdkmanager" emulator platform-tools 'system-images;android-33;google_apis;x86_64' > /dev/null
echo no | "$SM/avdmanager" create avd -n bf -d pixel_3a -k 'system-images;android-33;google_apis;x86_64' --force
C="$ANDROID_AVD_HOME/bf.avd/config.ini"
sed -i -E '/^(hw\.keyboard|hw\.lcd\.width|hw\.lcd\.height|hw\.lcd\.density|hw\.ramSize|hw\.mainKeys) *=/d' "$C"
printf 'hw.keyboard = yes\nhw.lcd.width = 1080\nhw.lcd.height = 2220\nhw.lcd.density = 440\nhw.ramSize = 3072\nhw.mainKeys = no\n' >> "$C"
nohup "$ANDROID_HOME/emulator/emulator" -avd bf -port 5580 -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect > saida/emulador.log 2>&1 &
sleep 20; pgrep -f 'qemu-system|emulator.*-avd bf' > /dev/null || { cat saida/emulador.log; exit 1; }
