# Lehký prohlížeč

Webový prohlížeč pro Android 6.0 a novější s vlastním jádrem Mozilla GeckoView 143. Systémový WebView nepoužívá.

## Struktura

```
LehkyProhlizec/
├── settings.gradle.kts              repozitáře včetně maven.mozilla.org
├── build.gradle.kts                 verze Android Gradle Plugin a Kotlinu
├── gradle.properties
├── keystore.properties.example      vzor pro vlastní podpis
├── gradlew, gradlew.bat, gradle/    Gradle Wrapper 8.11.1
└── app/
    ├── build.gradle.kts             SDK, procesory, GeckoView, podpis
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/example/geckobrowser/
        │   ├── MainActivity.kt      jádro, lišta, celá obrazovka
        │   ├── AddressParser.kt     adresa, nebo hledání
        │   └── PagePrompts.kt       seznamy <select>, alert, confirm, prompt
        └── res/                     layout, texty, barvy, motiv, ikony
```

## Který procesor

| Varianta | Knihovna | Kdy ji použít |
|---|---|---|
| `arm32` | `armeabi-v7a` | 32bitový Android. Funguje i na běžných 64bitových telefonech s Androidem 6. |
| `arm64` | `arm64-v8a` | Jen 64bitový Android. |

Zjištění přes USB: `adb shell getprop ro.product.cpu.abilist`

- Výpis obsahuje `arm64-v8a`: použijte `arm64`.
- Výpis obsahuje jen `armeabi-v7a,armeabi`: použijte `arm32`, i kdyby byl procesor 64bitový.
- Nevíte: použijte `arm32`.

## Android Studio

Potřebujete verzi Meerkat Feature Drop (2024.3.2) nebo novější.

1. **File > Open** a vyberte složku `LehkyProhlizec`. Počkejte na dokončení synchronizace.
2. Pokud Studio nabídne instalaci Android SDK 35, potvrďte ji.
3. V panelu **Build Variants** vyberte `arm32Debug` nebo `arm64Debug`.
4. Spusťte **Build > Generate App Bundles or APKs > Generate APKs**. Ve starších verzích se nabídka jmenuje **Build APK(s)**.

Nabízený upgrade Android Gradle Pluginu můžete odmítnout.

## Příkazová řádka

Potřebujete JDK 17 nebo 21 a Android SDK (`platforms;android-35`, `build-tools;35.0.0`). Cestu k SDK zadejte v proměnné `ANDROID_HOME`, nebo v souboru `local.properties` jako `sdk.dir=/cesta/k/Android/Sdk`.

```
./gradlew assembleArm32Debug      # jen 32bitové APK
./gradlew assembleArm64Debug      # jen 64bitové APK
./gradlew assembleDebug           # obě ladicí APK
./gradlew assembleRelease         # obě release APK
```

Ve Windows pište `gradlew.bat` místo `./gradlew`.

Výsledky:

```
app/build/outputs/apk/arm32/debug/app-arm32-debug.apk
app/build/outputs/apk/arm64/debug/app-arm64-debug.apk
app/build/outputs/apk/arm32/release/app-arm32-release.apk
app/build/outputs/apk/arm64/release/app-arm64-release.apk
```

Instalace: `adb install -r app/build/outputs/apk/arm32/debug/app-arm32-debug.apk`

## Vlastní podpis pro release

Bez nastavení se release podepíše ladicím klíčem. Pro vlastní použití to stačí, ke zveřejnění ne.

```
keytool -genkeypair -v -keystore release.jks -alias prohlizec -keyalg RSA -keysize 2048 -validity 10000
```

Potom zkopírujte `keystore.properties.example` jako `keystore.properties` a doplňte hesla. Klíč si zálohujte, bez něj aplikaci neaktualizujete.

## Co změnit

- Domovská stránka a vyhledávač: `res/values/strings.xml` (`home_url`, `search_url`)
- Barvy: `res/values/colors.xml`
- Trhané video: otevřete `about:config` a nastavte `media.av1.enabled` na `false`. Stránky pak pošlou video v jiném formátu, který starší telefony častěji dekódují hardwarově.

## Omezení

- GeckoView 143 už nedostává bezpečnostní opravy.
- Chybí panely, stahování a nahrávání souborů, výběr data a barvy a přihlašování HTTP Basic.
