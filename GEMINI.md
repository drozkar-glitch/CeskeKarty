# GEMINI.md — Projektový deník a občanka aplikace České karty

## 1. O aplikaci
- **Název aplikace:** České karty (`CeskeKarty`)
- **Identifikátor / Balíček:** `ceskekarty` / `cz.mares.ceskekarty` (`:composeApp` sdílený modul `cz.mares.ceskekarty.shared`)
- **Platformy:** Android + iOS (Kotlin Multiplatform + Compose Multiplatform Material 3)
- **Autor:** `© 2026 Created by Pavel Mareš`
- **Co aplikace dělá:**
  - Tradiční české jednohlavé mariášové karty (32 listů, pražský obraz „Bohemian pattern“ vložený přímo offline v kódu):
    - **Mariáš** — Volený (3 hráči), Licitovaný (3 hráči s dražbou) a Lízací (2 hráči).
    - **Prší** — 2 až 4 hráči.
    - **Sedma** — duel 1 na 1 nebo čtyřhra 2 na 2.
  - Přepínání mezi **Hospodskými** a **Svazovými (soutěžními)** pravidly u offline tréninku, živých online stolů i denních turnajů.
  - Virtuální bezplatná herní měna **tereziány** (startovní měšec 1000 tereziánů, denní odměna +100 tereziánů dle pražského času, Císařská podpora dorovnání na 200 tereziánů, kauce rozehraného rozdání, synchronizace a obnova účtu přes přezdívku + 4místný PIN, trvalé smazání účtu přímo v aplikaci dle Apple Guideline 5.1.1(v)).
  - **Denní večerní turnaje s pavoukem** (19:00 Prší, 20:00 Sedma, 20:30 Volený Mariáš) s automatickým doplněním volných míst turnajovými boty + rychlý offline pohár.
  - **Tři obtížnosti a osobnosti AI botů:** V offline tréninku i tréninkovém poháru volba **🌱 Lehká (Učedník — výhra 35 %, prohra 50 %)**, **🍺 Střední (Karbaník — výhra 70 %, prohra 75 %)** a **👑 Těžká (Mistr — výhra 115 %, prohra 100 %)** + 3 povahy jednotlivých botů (*Odvážný střelec, Rozvážný taktik, Opatrný obránce*).
  - **Hospodské zvukové hlášky** (offline IMA ADPCM klipy dekódované do PCM16 + český TTS fallback a syntetizované zvuky karet na plátně).

---

## 2. Architektura a klíčové soubory (KMP Varianta 2)

Projekt využívá čistou dvoumodulovou architekturu **Stavitel Aplikací — Varianta 2** (Gradle `9.9.3`, AGP `9.5.3`, Kotlin `2.5.0`, Compose Multiplatform `1.13.0`, JDK `21`, `compileSdk` `37.2`, `targetSdk = 37`, `minSdk = 24`, R8 minifikace + 16 KB stránky paměti, bez zastaralého `iosX64()`):

- **Kořen a CI/CD:**
  - `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties` — konfigurace Varianty 2 (`rootProject.name = "ceskekarty"`, `:composeApp`, `:androidApp`) se záložními Maven zrcadly.
  - `.github/workflows/build.yml` — GitHub Actions pipeline napojená na trezor `ios-keys` pro sestavení a publikaci Android (`.aab`/`.apk`) a iOS (`.ipa`).
  - `cloudflare/worker.js` — Cloudflare Worker pro bezpečné serverové míchání 32 karet (`/deal`), ověřený čas pro turnaje (`/time`) a kontrolu 60s timeoutu (`/check-timeout`).
- **Spouštěcí Android modul (`androidApp/`):**
  - `androidApp/build.gradle.kts` & `androidApp/proguard-rules.pro` — aplikační modul se zapnutým R8 (`isMinifyEnabled = true`, `isShrinkResources = true`), 16 KB zarovnáním (`useLegacyPackaging = false`) a pravidly pro `CredentialManager`.
  - `androidApp/src/main/kotlin/cz/mares/ceskekarty/MainActivity.kt` — vstupní aktivita (`enableEdgeToEdge()`).
  - `androidApp/src/main/kotlin/cz/mares/ceskekarty/AppPreviews.kt` — bezstavové Light & Dark `@Preview` (`412x915`) pro Google Android CLI.
  - `androidApp/src/main/res/` — vektorová 3D ikona bez textu (`drawable/ic_launcher*.xml` s `<layer-list>`, `mipmap-anydpi-v26/ic_launcher.xml` s `<adaptive-icon>`) a `values/strings.xml`.
- **Sdílený KMP modul (`composeApp/`):**
  - `App.kt` — hlavní navigace, domovská obrazovka, přihlášení/obnova účtu přes PIN a Správce hesel, online lobby, čekárna, TOP 50 žebříček (`LazyColumn`) a přehled pravidel se správou/smazáním účtu.
  - `CredentialBridge.kt` (+ `.android.kt`, `.ios.kt`) — `expect/actual` integrace Android Správce hesel (`androidx.credentials:1.6.0` s rozbalením `Activity` přes `ContextWrapper`, na iOS čistý stub se skrytým tlačítkem).
  - `GameTableScreen.kt`, `GameTablePanels.kt`, `GameTablePanelsMarias.kt`, `CardCanvas.kt` — herní stůl, vykreslování karet, vyúčtování tereziánů a online synchronizace tahů s monotónní ochranou verze stavu.
  - `PrsiEngine.kt`, `PrsiBotAi.kt` — logika a AI pro Prší (Hospodská i Svazová pravidla).
  - `SedmaEngine.kt` — logika a AI pro Sedmu (1v1 i čtyřhra 2v2, spálená na stole / z ruky).
  - `MariasEngine.kt`, `MariasVariantyEngine.kt`, `MariasSvazovaPravidla.kt`, `MariasBotAi.kt` — kompletní pravidla a AI pro Volený, Licitovaný a Lízací Mariáš.
  - `OnlineManager.kt` — Firebase Realtime Database REST klient (`mares-games-default-rtdb`), správa účtů, měšce, denní odměny, živých stolů (s hashováním PINu soukromých stolů a obfuskací stavu hry) a TOP 50 žebříčku.
  - `TournamentModels.kt`, `TournamentManager.kt`, `TournamentBracketScreen.kt` — denní rozvrh turnajů podle pražského času a turnajový pavouk.
  - `AudioHlasky.kt`, `HospodaAudioBanky.kt`, `HospodaAudioData.kt`, `BohemianDeckData.kt`, `KartyPlatform.kt` (+ `.android.kt`, `.ios.kt`) — zvukové hlášky, grafika karet, lokální úložiště, haptika a SHA-256.
- **iOS projekt (`iosApp/`):**
  - Xcode obálka napojená na statický framework `ComposeApp` (`BUNDLE_ID = cz.mares.ceskekarty`, `CADisableMinimumFrameDurationOnPhone = true`).

---

## 3. Poslední hotové změny (Prosinec 2026)
1. **Migrace na KMP Variantu 2 a sjednocení CI:**
   - Projekt rozdělen na `:composeApp` (`com.android.kotlin.multiplatform.library`) a `:androidApp` (`com.android.application`), povýšen na Gradle `9.9.3`, AGP `9.5.3`, Kotlin `2.5.0`, Compose `1.13.0`, JDK `21`, `compileSdk 37.2`, `targetSdk 37`, R8 minifikaci + `proguard-rules.pro`, 16 KB stránky paměti a Light/Dark `@Preview` v `AppPreviews.kt`. Odstraněn cíl `iosX64()`.
   - V `.github/workflows/build.yml` aktualizovány úlohy na `:androidApp`, JDK 21, Gradle 9.9.3, cesta k ikonám pro iOS generátor a opraven auto-bump `APP_VERSION` při publikaci do App Store Connect.
2. **Sjednocení pravidel a hlášek hospodského Prší:**
   - Opraveny texty pravidel (`CardModels.kt`, `App.kt`), nápověda v ruce (`GameTablePanelsMarias.kt`), logika enginu (`PrsiEngine.kt`, `PrsiBotAi.kt`) i spouštění zvukového klipu `"p_cervena7"` (`AudioHlasky.kt`): aktivní stojící Eso lze přebít výhradně dalším Esem, právě dohraného soupeře lze vrátit zpět do hry **výhradně Červenou sedmou** (nikoliv jinou sedmičkou) a ve dvou zbývajících hráčích nelze skončit samotným posledním Esem (pokud soupeř stojí, vynášející musí Eso potvrdit líznutím karty; pokud soupeř přebije Esem, vynášející stojí bez karet a vyhrává).
3. **Zabezpečení online stolů, ochrana pollingu a žebříček TOP 50:**
   - V `GameTableScreen.kt` přidána monotónní kontrola `nejvyssiZpracovanaVerze` a zámek během probíhajícího odesílání tahu / volby barvy Svrškem, aby starší rozjetý `GET` nikdy nepřepsal právě odehraný lokální tah.
   - V `OnlineManager.kt` přidáno SHA-256 hashování PINu soukromých stolů (`h:...`), XOR+Base64 obfuskace stavu stolu (`enc1:...`) se zpětnou kompatibilitou a okamžité smazání dočasného `/deal.json` po rozdání karet přes Cloudflare Worker.
   - Žebříček omezen na **TOP 50** (+ vlastní pořadí přihlášeného hráče mimo TOP 50) a přepsán v `App.kt` na `LazyColumn`.
4. **Android Správce hesel a systémový motiv:**
   - Přidán `CredentialBridge` (`CredentialManager 1.6.0` na Androidu, čistý stub na iOS) pro uložení a vyplnění přezdívky + 4místného PINu po klepnutí na `🔑 Vyplnit uložený účet`.
   - `App.kt` napojen na `isSystemInDarkTheme()` se zachováním tradičního zeleného karetního plátna.
5. **Tři úrovně obtížnosti botů, osobnosti a odstupňované odměny v tereziánech:**
   - Přidán enum `ObtiznostBota` (`LEHKA` 35 % / 50 %, `STREDNI` 70 % / 75 %, `TEZKA` 115 % / 100 %) s přepínačem v Tréninku (`App.kt`) i Tréninkovém poháru (`TournamentBracketScreen.kt`), uložením volby v `KartyPlatform.kt`, štítkem u stolu a přepočtem odměn i kaucí v `GameTableScreen.kt` (online turnajoví boti hrají vždy na úrovni `TEZKA`).
   - Přidány povahy 9 botů (`PovahaBota` v `TournamentModels.kt`) a posílena úroveň `TEZKA` (Mistr): v Mariáši (`MariasBotAi.kt`, `MariasVariantyEngine.kt`) hospodský blaf, flekování až do `Tutti / Boty / Kalhoty`, souhra a mazání obrany + dopočet koncovky už od 6. štychu; v Prší (`PrsiBotAi.kt`) 28 Monte Carlo světů a hloubka až 7 tahů; v Sedmě (`SedmaEngine.kt`) 32 světů ve čtyřhře a odstupňování Učedníka a Karbaníka.

---

## 4. Plán dalších úprav / TODO
- Při případném budoucím zpřísnění Firebase Security Rules v `mares-games-default-rtdb` využít na straně serveru ověření `pinHash` a omezení zápisu cizích uzlů.
- Možnost rozšíření statistik hráče (počet vyhraných her v Mariáši / Prší / Sedmě a úspěšnost uhraných Stovek, Betlů a Durchů).
