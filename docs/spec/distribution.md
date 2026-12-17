# Dystrybucja paczek i migracja

Specyfikacja dystrybucji APK oraz bibliotek HAL (Android/Maven, .NET/NuGet i TypeScript/npm), konfiguracji klientów,
przebiegu wydania, migracji historii z GitHub Packages oraz weryfikacji przed przełączeniem.
Wynika z planu, rozdz. 16 i 18.5.

## 1. Rejestry

| Przeznaczenie | Adres |
|---|---|
| Publikacja i dostęp prywatny | `https://registry.caston.pl/` |
| Publiczny katalog | `https://hal-registry.duma.dev/` |
| Publiczny Maven | `https://hal-registry.duma.dev/maven` |
| Publiczne APK po nadaniu dostępu | `https://hal-registry.duma.dev/generic/hal-service%2F<applicationId>/<wersja>` |
| Publiczny NuGet | `https://hal-registry.duma.dev/nuget/index.json` |
| Prywatny NuGet | `https://registry.caston.pl/nuget/index.json` |
| Publiczny npm | `https://hal-registry.duma.dev/npm/` |
| Prywatny Maven / npm | `https://registry.caston.pl/maven`, `https://registry.caston.pl/npm/` |

Adres głównego rejestru konfiguruje się przez `REGISTRY_URL` (zmienna środowiskowa, właściwość Gradle
`registry.url`, zmienna repozytorium GitHub `REGISTRY_URL`). Domyślnie `https://registry.caston.pl`.

Rejestr jest domyślnie prywatny; publiczna widoczność to osobne ustawienie właściciela rejestru
(sekcja *Public* w panelu). Pakiet publiczny nie zadziała bez swoich zależności — grants publiczne
muszą obejmować `dev.duma.android.hal`, `dev.duma.android.hal.vendor` i `@kduma-autoid/*`
(albo zależności tranzytywne).

Odczyt jest protokołem tylko do odczytu (`GET`/`HEAD`). **Zapis odbywa się wyłącznie przez `sreg`**
(deklaracja `init` -> wysyłka plików presigned -> `commit`). Dlatego Gradle nie publikuje po HTTP do rejestru,
a `npm publish` nie jest używany.

## 2. Współrzędne paczek

- NuGet: `KDuma.AutoId.Hal.Client` w wersji `projectVersion`. Przed pierwszą publikacją włącz
  ekosystem `nuget` w rejestrze i nadaj projektowi OIDC uprawnienia `publish` i `read` do
  `nuget:kduma.autoid.hal.client`. Włącz też publiczny odczyt tej paczki dla instalacji bez tokenu.
  Aplikacje z osadzonymi pluginami korzystają dodatkowo z Maven.

- Maven: `dev.duma.android.hal:<artifactId>:<projectVersion>`, `artifactId` = nazwa projektu Gradle.
  Biblioteki producentów urządzeń: `dev.duma.android.hal.vendor:<artifactId>:<wersja AAR>`.
- Publikowane moduły Androida klienta: `hal-client`, `hal-client-core`, `hal-client-aidl`, `hal-client-contract`,
  `hal-client-routing`, `hal-client-embedded`, `hal-client-provider`, `hal-client-bridge`, a ponadto
  `hal-routing-core` (`shared/`), `hal-contract` oraz plugin demonstracyjny `plugin-generic-demo-lib`
  (wymagany przez przykłady Expo, Capacitora i MAUI).
- Biblioteki z `:plugins:` są publikowane domyślnie, również moduły pomocnicze i warianty
  `stable` / `development`. Aby wyłączyć moduł, dodaj `publishLibrary=false` w jego `gradle.properties`.
  Biblioteka publiczna musi mieć komplet dostępnych zależności. Nazwa projektu musi być unikalna,
  bo staje się `artifactId`. Dla wersji 0.0.18 obowiązywała wcześniejsza lista jawnie włączonych modułów.
- Pozostałe biblioteki wymagają `publishLibrary=true`. Wewnętrzne moduły `:service:transport:`
  pozostają w aplikacji i nie są publikowane ani w Maven, ani w GitHub Releases.
- Każda aplikacja ma własny pakiet generic `hal-service/<applicationId>`. Identyfikator pochodzi
  z manifestu podpisanego APK. Warianty tej samej aplikacji trafiają do jednej wersji pakietu
  jako osobne pliki o nazwach identycznych jak w GitHub Releases. Przykładowo pakiet
  `hal-service/dev.duma.android.hal.plugins.dymo` zawiera oba APK DYMO (stable i development).
  HAL Service ma osobny pakiet z czterema wariantami. Każdy przykład ma własny pakiet.
  Po przeniesieniu bundle’a do osobnego repozytorium zachowaj `applicationId` i klucz podpisu.
  Wersję pakietu wyznacza tag repozytorium wydającego aplikację, więc historia może być kontynuowana niezależnie.
- npm: `@kduma-autoid/<nazwa>`; publikowane są wszystkie pakiety z `clients/ts/packages/*` bez `"private": true`.
- Wersje: jedna wersja projektu (`projectVersion` w `gradle.properties`, tak samo w `package.json` pakietów);
  nadaje ją `release.yml`. Mechanizm wersjonowania jest bez zmian.

POM-y generowane przez Gradle są *effective POM* (bez `<parent>` i bez `${...}`), czego wymaga rejestr.
Rejestr sam wylicza sumy kontrolne (`.md5/.sha1/.sha256/.sha512`) i `maven-metadata.xml`; `sreg` pomija takie pliki
w katalogu Gradle (publikacja pliku o takiej nazwie jest odrzucana).

## 3. Konfiguracja konsumentów

### 3.1. Maven / Gradle — dostęp publiczny (po ustawieniu widoczności)

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://hal-registry.duma.dev/maven")
            content { includeGroupByRegex("dev\\.duma\\.android\\.hal(\\.vendor)?") }
        }
    }
}
```

```kotlin
dependencies { implementation("dev.duma.android.hal:hal-client:<wersja>") }
```

Jeżeli aplikacja pobiera `plugin-sunmi-scanner-ss2222-lib` i sama nie ma wymiaru
`stability`, wybierz wariant w module aplikacji. Do testów funkcji eksperymentalnych można podać
`development` w miejsce `stable`.

```kotlin
android {
    defaultConfig {
        missingDimensionStrategy("stability", "stable")
    }
}
```

Biblioteki producenta w grupie `dev.duma.android.hal.vendor` zawierają POM i pojedynczy AAR.
Gdy serwer dla żądania `HEAD` zwraca 404 mimo działającego pobierania przez `GET`, Gradle może
szukać pliku JAR zamiast AAR. Poniższa reguła wskazuje plik dla tej grupy, zachowując zależności
z POM. Projekt HAL i weryfikator stosują tę samą regułę. Nie jest ona potrzebna do samego `hal-client`.

Ta reguła rozstrzyga rozszerzenie pliku. Jeśli Gradle ma już kopię z innego repozytorium,
może nadal wysłać `HEAD`, również dla pliku POM. Przy `HEAD 404` i działającym `GET` sprawdź
pobieranie z nowym `GRADLE_USER_HOME`, bez usuwania dotychczasowego cache. Serwer powinien
obsługiwać `HEAD` dla tych samych zasobów i uprawnień co `GET`.

```kotlin
dependencies {
    components {
        all {
            if (id.group == "dev.duma.android.hal.vendor") {
                val aar = "${id.name}-${id.version}.aar"
                allVariants {
                    withFiles {
                        removeAllFiles()
                        addFile(aar)
                    }
                }
            }
        }
    }
}
```

### 3.2. Maven / Gradle — dostęp prywatny

Poświadczenie odczytu to token `projekt:sekret`; dla Basic: login = `projekt`, hasło = `sekret`.

```kotlin
maven {
    url = uri("https://registry.caston.pl/maven")
    credentials {
        username = providers.gradleProperty("registry.user").orNull
        password = providers.gradleProperty("registry.token").orNull
    }
    content { includeGroupByRegex("dev\\.duma\\.android\\.hal(\\.vendor)?") }
}
```

`~/.gradle/gradle.properties`: `registry.user=projekt`, `registry.token=sekret`.
Nie commituj sekretów do repozytorium.

### 3.3. Ten projekt (`settings.gradle.kts`)

Gradle pobiera biblioteki HAL z prywatnego rejestru (`REGISTRY_URL`, domyślnie
`https://registry.caston.pl`, ścieżka `/maven`), a następnie z publicznego
`https://hal-registry.duma.dev/maven`. Bez poświadczeń pomija prywatny rejestr.
Oba wpisy obejmują tylko grupy `dev.duma.android.hal` i `dev.duma.android.hal.vendor`.
Gradle pomija Google Maven i Maven Central przy wyszukiwaniu tych grup.

Prywatny rejestr przyjmuje `REGISTRY_TOKEN` w formacie `projekt:sekret`, parę `REGISTRY_USER`
i `REGISTRY_TOKEN` (sam sekret) lub właściwości Gradle `registry.user` i `registry.token`.

### 3.4. npm — dostęp publiczny

`.npmrc` projektu (działa dla npm i pnpm):

```ini
@kduma-autoid:registry=https://hal-registry.duma.dev/npm/
```

### 3.5. npm — dostęp prywatny

```ini
@kduma-autoid:registry=https://registry.caston.pl/npm/
//registry.caston.pl/npm/:_authToken=${REGISTRY_TOKEN}
```

`REGISTRY_TOKEN` = `projekt:sekret`. Wygodnie: `sreg auth npm --write .npmrc` dopisuje linię z tokenem
(linię `@kduma-autoid:registry=` trzeba dodać ręcznie).

### .NET for Android i MAUI

[Instrukcja instalacji biblioteki](../../clients/dotnet/README.md) opisuje źródło NuGet,
wymagane narzędzia i deklaracje pluginów w projekcie. Zachowaj nuget.org dla bibliotek zależnych.
Przykład MAUI ma identyfikator `dev.duma.android.hal.example.maui` i osobny pakiet generic.

## 4. Przebieg wydania (nowe wersje)

1. Ręcznie uruchamiany **Release** (`release.yml`) podbija wersję w `gradle.properties` i `package.json`, commit,
   tag `vX.Y.Z` i uruchamia **Build** na tagu (bez zmian).
2. W **Build** (`build.yml`) zadanie `build-android` uruchamia testy, `assembleRelease` oraz
   `scripts/ci/stage-maven.sh`. Przed publikacją CI porównuje
   współrzędne z `build/registry-staging` z listą projektów, a następnie pobiera zależności obu
   wariantów w osobnym projekcie Gradle.
   Zadanie `publish-android` umieszcza tylko APK w GitHub Releases i w pakietach generic.
   Przy ponowieniu wykorzystuje już opublikowane APK z GitHuba po sprawdzeniu podpisu,
   bo nowa kompilacja tego samego tagu może dać inne bajty. Dołącza brakujące pliki.
   `sreg generic publish --spec files.json --no-append --skip-existing` przesyła osobno komplet wariantów każdej aplikacji
   (maksymalnie 64 pliki na pakiet). Weryfikacja wymaga identycznego zestawu nazw, rozmiarów, sum SHA-256 i etykiet, również po pominięciu
   istniejącej wersji. Buildy bez tagu zachowują pliki APK i AAR w artefakcie CI i sprawdzają listę APK lokalnie.
   Następnie przy wydaniu `scripts/registry/publish-maven.sh` dla każdej wersji artefaktu wywołuje
   `sreg maven publish --from-dir … --coords g:a --version v`.
   Zadanie obejmuje biblioteki Android/JVM grupy `dev.duma.android.hal`; biblioteki producentów (`:vendor`)
   publikuje wyłącznie `publish-vendor-aars.yml` (patrz pkt 7).
   Równoległe zadanie `build-dotnet` uruchamia `scripts/ci/build-dotnet.sh`. Buduje natywny adapter,
   uruchamia testy, tworzy paczkę NuGet i kompiluje przykład MAUI z tej paczki oraz lokalnego Maven.
   Artefakt `dotnet-sdk` zawiera plik `.nupkg`. Zadanie `publish-android` podpisuje
   `example-maui-<wersja>.apk` z pozostałymi przykładami. Na tagu, po publikacji Maven,
   `scripts/registry/publish_nuget.py` uruchamia `sreg nuget publish --archive` i porównuje SHA-256
   pobranej paczki z lokalną, również przy ponowieniu wydania.
3. Zadanie `publish-npm`: instalacja, build, testy, potem `scripts/registry/publish-npm.sh`: `pnpm pack` każdego
   publicznego pakietu (zamienia `workspace:*` na konkretną wersję; skrypt odrzuca tarball, w którym została
   specyfikacja `workspace:`/`link:`/`file:`), następnie `sreg npm publish --archive … [--tag …]`.
4. Uwierzytelnienie: **GitHub OIDC** (`permissions: id-token: write`, `sreg --oidc`) — brak długoterminowego sekretu publikacji.
   `sreg` jest instalowany w ustalonej wersji **v0.5.0** przez `scripts/registry/install-sreg.sh` z weryfikacją sha256
   przypiętą w skrypcie. (Zamiast oficjalnej akcji `kduma-OSS/serverless-registry-action`: potrzebujemy jednej pętli
   po wielu wersjach artefaktów, trybu `--dry-run` oraz tego samego kodu lokalnie i na Macu przy migracji;
   akcja publikuje jeden pakiet na wywołanie i jest wskazywana ruchomym tagiem `@v1`.)
5. Niepowodzenie publikacji **kończy workflow błędem** (brak `continue-on-error`). Skrypty próbują opublikować wszystkie
   pakiety i dopiero potem kończą się kodem 1. `--skip-existing` jest przekazywane do `sreg` (jego własna opcja:
   wersja już opublikowana kończy się kodem 0); sukcesem jest **wyłącznie** kod 0, więc błąd użycia (kod 2) nie jest
   mylony z „już istnieje". Zgodność zawartości sprawdza weryfikacja (pkt 6).
   Przed publikacją krok `scripts/registry/check-release-version.sh` wymaga, by tag (`vX.Y.Z`) był równy `projectVersion`
   i wersji każdego publicznego pakietu npm — niepodbity tag kończy workflow błędem, a nie „pominięciem istniejących".
   Wydanie z tagu publikuje tylko grupę `dev.duma.android.hal` (`publish-maven.sh --group …`, dopasowanie dokładne);
   biblioteki vendor publikuje wyłącznie `publish-vendor-aars.yml`.
   Ponowne uruchomienie częściowo opublikowanego tagu jest bezpieczne, bo archiwa są powtarzalne (`build.gradle.kts`:
   `isPreserveFileTimestamps = false`, `isReproducibleFileOrder = true` dla każdego `AbstractArchiveTask`, także AGP
   `BundleAar`): `--skip-existing` pomija już wysłane wersje, a weryfikacja sha256 nie widzi różnic. Sprawdzone
   empirycznie (dwa czyste buildy po „touch" źródeł, AAR + JAR + sources/javadoc: identyczne sumy). Gdyby mimo to
   weryfikacja zgłosiła niezgodność sha256 dla wersji już w rejestrze (np. zmieniła się zawartość generowana przez
   toolchain), **nie** nadpisuj jej — opublikowana wersja jest niezmienna; wypuść kolejną wersję (nowy tag `vX.Y.Z+1`).
6. Weryfikacja po publikacji (zawsze, na każdym buildzie tagu; bez sekretu odczytu): `scripts/registry/verify_registry.py --auth oidc`
   czyta rejestr **tokenem GitHub OIDC** zadania (`_:gh.<jwt>`, audience = `REGISTRY_URL` bez końcowego `/`, tak samo jak
   w `sreg --oidc`), porównuje sha256 każdego wysłanego pliku z rejestrem, przegląda POM-y i zależności (patrz sekcja 7).
   Token ID żyje kilka minut: skrypt pobiera go leniwie, odnawia po ok. 4 minutach i raz po odpowiedzi 401 oraz nigdy
   go nie wypisuje (w Actions dodatkowo `::add-mask::`). Rejestr może pokazywać świeżo opublikowane wersje z opóźnieniem
   do ok. 1 minuty (propagacja KV; przy dostępie tranzytywnym dodatkowo do 60 s), dlatego weryfikacja **czeka i ponawia**
   (`--settle-timeout`, domyślnie 180 s, co `--poll-interval` 15 s), dopóki jedynymi problemami są „jeszcze niewidoczne"
   (404, brak wersji w metadanych/packumencie, niedostępna zależność). Niezgodność zawartości (sha256, `integrity`)
   wersji, która jest widoczna, kończy weryfikację błędem od razu. Dla narzędzi z własnym HTTP (Gradle)
   `verify_registry.py token` wypisuje świeży token `_:gh.<jwt>`; `verify-gradle-resolution.sh` pobiera go tuż przed Gradle.
7. **Publish Vendor AARs** (`publish-vendor-aars.yml`, ręczny) publikuje biblioteki producentów tą samą ścieżką.
8. Zmiany poza tagiem: PR i `main` budują i **stage'ują** publikacje oraz pakują npm w trybie `--dry-run`, żeby
   błędy publikacji wychodziły przed dniem wydania.

### Zmienne i sekrety repozytorium

| Nazwa | Rodzaj | Opis |
|---|---|---|
| `REGISTRY_URL` | zmienna | adres rejestru; musi być identyczny z `PUBLIC_URL` workera (audience OIDC); domyślnie `https://registry.caston.pl` |
| `REGISTRY_OIDC_PROJECT` | zmienna, opcjonalna | nazwa projektu, gdy rejestr nie ustali go z repozytorium |
| `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD` | sekrety | bez zmian (podpis APK) |

Brak statycznego poświadczenia odczytu i sekretu `REGISTRY_READ_TOKEN`: CI czyta rejestr tokenem OIDC.

Po stronie rejestru: poświadczenie `ci-hal-service` (role *read* i *publish*; grants: `maven` `dev.duma.android.hal:*`,
`maven` `dev.duma.android.hal.vendor:*`, `npm` `@kduma-autoid/*`, **`generic` `hal-service/*`**) z trzema wpisami *GitHub Actions* dla
`kduma-autoid/android-hal-service`:

| Ref | Workflow | Zakres |
|---|---|---|
| `refs/tags/v*` | `.github/workflows/build.yml` | read + publish (wydanie: publikacja i weryfikacja) |
| `refs/heads/main` | `.github/workflows/publish-vendor-aars.yml` | read + publish |
| `refs/heads/main` | `.github/workflows/verify-registry.yml` | read (workflow trzeba uruchamiać z `main`) |

Przed pierwszym wydaniem z APK w rejestrze nadaj poświadczeniu `ci-hal-service` dostęp
**read + publish** dla ekosystemu `generic` i wzorca `hal-service/*` (wszystkie wersje).
Wpis OIDC dla tagów pozostaje ten sam. Aby udostępnić APK bez logowania, dodaj również grant
`generic:hal-service/*` w konfiguracji publicznego repozytorium `hal-registry.duma.dev`.
Przy wydzielaniu pluginu utwórz osobne poświadczenie OIDC dla repozytorium, workflow i tagów pluginu
z dostępem wyłącznie do jego pakietu APK (np. `generic:hal-service/dev.duma.android.hal.plugins.dymo`).
Zastąp szeroki grant publikacji w monorepo listą pozostających w nim pakietów.

W adresach HTTP zakoduj ukośnik w nazwie pakietu jako `%2F`.
Metadane pod adresem `/generic/hal-service%2F<applicationId>/<wersja>` zawierają nazwy plików i sumy SHA-256.
Pojedynczy plik pobierzesz z `/generic/hal-service%2F<applicationId>/<wersja>/<nazwa.apk>`, podążając za
przekierowaniem. Wersja w adresie nie zawiera początkowego `v`.

### Etykiety APK

Każdy plik APK usługi ma dwie etykiety.
`device` wskazuje wariant urządzenia (`generic` lub `sunmi`), a `stability` wariant pluginów
(`stable` lub `development`). Bundle pluginu ma tylko etykietę `stability`, również gdy jego
nazwa zawiera `sunmi`. Aplikacje przykładowe pozostają bez etykiet.

Skrypt odczytuje warianty Gradle z nazw plików nadawanych przez krok `Collect APKs`.
Brak końcówki `-development` oznacza `stable` dla usługi i bundli. W jednym pakiecie
każda kombinacja etykiet musi być unikalna.

Tak pobierzesz stabilny wariant HAL Service dla Sunmi z najnowszego wydania przez CLI.
Opcja `--sole` wymaga dokładnie jednego pasującego pliku.

```sh
sreg generic get hal-service/dev.duma.android.hal.service latest \
  --registry https://hal-registry.duma.dev \
  --label device=sunmi --label stability=stable --sole --out ./sunmi.apk
```

Ten sam plik można pobrać przez publiczne API, podążając za przekierowaniem.

```sh
curl -fL -o sunmi.apk \
  'https://hal-registry.duma.dev/generic/hal-service%2Fdev.duma.android.hal.service/latest/-/download?label=device:sunmi&label=stability:stable'
```

Dla bundle’a użyj jego nazwy pakietu i tylko filtra `stability`. Aby uzyskać listę
pasujących plików zamiast pobierać APK, usuń `/-/download` z adresu API.

### Skrypty

| Skrypt | Opis |
|---|---|
| `scripts/registry/install-sreg.sh` | instalacja `sreg` v0.5.0 z weryfikacją sha256 |
| `scripts/registry/publish-maven.sh` | `sreg maven publish` dla każdej wersji artefaktu z `build/registry-staging`; `--dry-run`, `--sreg-dry-run`, `--skip-existing`, `--group` (dokładna grupa), `--auth oidc\|token` |
| `scripts/registry/check-release-version.sh` | tag wydania = `projectVersion` = wersje publicznych pakietów npm |
| `python3 -I scripts/registry/publish_apks.py` | `[--dry-run] WERSJA KATALOG`, podział APK przez `aapt2` (Build Tools 37.0.0 w `ANDROID_HOME` lub `PATH` przy braku `ANDROID_HOME`), publikacja generic dla zgodnego tagu przez OIDC i kontrola manifestów |
| `scripts/registry/publish-npm.sh` | `pnpm pack` + `sreg npm publish --archive`; te same opcje, plus `--tag` |
| `scripts/registry/verify_registry.py` | weryfikacja Maven, npm i NuGet (`all`) lub APK (`generic --apk-dir KATALOG --version WERSJA`), prywatna przez OIDC lub token, publiczna anonimowo. Opcje `--auth`, `--settle-timeout`, podpolecenie `token` |
| `scripts/registry/verify-gradle-resolution.sh` | czysty projekt Gradle z samymi repozytoriami Google, Maven Central i rejestrem |
| `scripts/registry-migration/migrate.py` | jednorazowa migracja historii (sekcja 5) |

Lokalnie: `scripts/ci/stage-maven.sh` i `scripts/registry/publish-maven.sh --dry-run`
pokazują, co zostałoby wysłane, bez żadnego połączenia z rejestrem.

## 5. Migracja historii z GitHub Packages

Jednorazowe narzędzie `scripts/registry-migration/migrate.py` (Python 3, biblioteka standardowa), uruchamiane na Macu
z lokalnym `gh` (`read:packages`) i skonfigurowanym `sreg`. Pełna procedura dla właściciela:
`scripts/registry-migration/README.md`.

Podkomendy: `inventory`, `download`, `manifest`, `plan` / `import --dry-run`, `import`, `verify`, `report`.
Zasady:

- obejmuje wszystkie wersje Maven (z klasyfikatorami, `.module`, sources, javadoc) i npm (tarballe + dist-tagi)
  oraz biblioteki producentów (`dev.duma.android.hal.vendor`);
- manifest zawiera sha256 każdego pliku; proces jest wznawialny (plik stanu) i idempotentny;
- wersja istniejąca w rejestrze z inną zawartością jest zgłaszana (`conflict`) i pomijana — nic nie jest nadpisywane;
  `--skip-existing` jest przekazywane do `sreg` dopiero po porównaniu sum;
- Maven: jedno wywołanie `sreg` na wersję artefaktu, z odtworzonym drzewem Maven 2 bez plików sum kontrolnych;
- npm: tarballe rosnąco wg semver, z `--tag` odpowiadającym oryginalnemu dist-tagowi;
- narzędzie migracyjne ma wyłącznie dostęp do odczytu w GitHub Packages.

## 6. Przełączenie na Serverless Registry

Historia obejmuje 46 wersji Maven i 154 wersje npm. W dziewięciu wersjach
`plugin-sunmi-sunmiperipher-sdk` (0.0.0–0.0.5 oraz 0.0.7–0.0.9) poprawiono POM i Gradle Module
Metadata. Lokalną zależność `sunmiperipher_sdk_v1.0.2` zastąpił artefakt
`dev.duma.android.hal.vendor:sunmiperipher-sdk:1.0.2` z identycznym plikiem AAR.
Porównanie z oryginalnymi metadanymi wykaże różnice w tych 18 plikach.

W projektach korzystających ze starych adresów GitHub Packages zaktualizuj konfigurację
Maven i npm zgodnie z sekcją 3. Sprawdź też adresy archiwów w plikach blokady zależności.
Przed usunięciem kopii z GitHuba sprawdź sumy kontrolne, uruchom pełny build bez GitHub Packages
i wykonaj **Verify Registry** z `public=true` (sekcja 7). W GitHub Releases zachowaj APK oraz
wszystkie AAR bez identycznego odpowiednika w tej samej wersji Maven.

## 7. Weryfikacja przed przełączeniem (plan 16.2, 18.5)

Workflow **Verify Registry** (`verify-registry.yml`, zadanie `verify-registry`; ręczny lub `workflow_call`):

1. `scripts/registry/verify_registry.py all` (uwierzytelniony): dla każdej wymaganej wersji artefaktu
   `dev.duma.android.hal*` (lista z repozytorium według reguł z sekcji 2 oraz AAR-y vendor) sprawdza POM i plik główny;
   następnie przegląda POM-y — każda zależność `dev.duma.android.hal*` (poza zakresem `test`) musi się rozwiązać w rejestrze,
   a każda inna zależność bezpośrednia musi istnieć w Google Maven / Maven Central. Dla npm: packument, pobranie
   tarballa, zgodność `dist.integrity` i spełnialność zakresów zależności `@kduma-autoid/*`. Opcja `--staging` / `--pack-dir`
   dodatkowo porównuje sha256 lokalnych plików z rejestrem.
2. `scripts/registry/verify-gradle-resolution.sh`: czysty projekt Gradle z repozytoriami wyłącznie Google, Maven Central
   i rejestr pobiera biblioteki HAL wraz z zależnościami tranzytywnymi osobno dla `stable` i `development`.
   Przy sprawdzaniu rejestru skrypt używa tymczasowego `GRADLE_USER_HOME`, aby przetestować
   pierwszą instalację bez bibliotek z innych repozytoriów. Nie sprawdza migracji starego cache.
   Workflow `Build` uruchamia ten sam test przed publikacją na lokalnym katalogu Maven z bieżącego buildu.
   Publiczne pobieranie można sprawdzić bez poświadczeń poleceniem
   `scripts/registry/verify-gradle-resolution.sh --repo-url https://hal-registry.duma.dev/maven` (domyślnie
   dla wersji z `gradle.properties`).
3. Z `public=true`: `scripts/registry/verify-npm-install.sh --registry https://hal-registry.duma.dev/npm/` — czyste
   konsumenty Expo i Capacitor (tymczasowy katalog, tylko `.npmrc` z `@kduma-autoid:registry=`, instalacja przez `npm`,
   nie pnpm, wraz z peer-zależnościami `expo`, `react-native`, `@capacitor/core`; bez poświadczeń). Sprawdza: ładowanie
   `app.plugin.js` i eksport funkcji config pluginu, obecność `android/build.gradle` oraz `HalClientModule.kt`
   (Expo), działanie binarki `hal-capacitor-sync` (`--help` oraz czyste zakończenie błędem bez projektu), obecność
   `android/build.gradle` i `HalClientPlugin.java` oraz import ESM wejścia pakietu w Node 22 (Capacitor), a także
   że wszystkie zależności `@kduma-autoid/*` rozwiązały się w tej samej wersji. Lokalnie, bez rejestru:
   `scripts/registry/verify-npm-install.sh --tarballs <katalog z .tgz z pnpm pack>` (`--skip-peers` pomija
   ciężki peer `react-native`).
4. Z `public=true`: `verify_registry.py all --public` — te same sprawdzenia przeciwko `https://hal-registry.duma.dev`
   **bez żadnych poświadczeń** (dowód, że paczki publiczne są dostępne bez GitHub/rejestru).

Ręcznie (lokalnie): `REGISTRY_TOKEN=projekt:sekret python3 -I scripts/registry/verify_registry.py all`
oraz `python3 -I scripts/registry/verify_registry.py all --public`.

Kryteria akceptacji (plan 18.5), które nie są pokryte tymi skryptami i zostają do ręcznego sprawdzenia:
pełny build aplikacji na urządzeniu; sama instalacja SDK w czystych projektach Android (punkt 2), Expo i Capacitor
(punkt 3) jest automatycznie sprawdzana.

## 8. Testy skryptów

```bash
python3 -I -m unittest discover -s scripts/registry/tests -t scripts/registry/tests
python3 -I -m unittest discover -s scripts/registry-migration/tests -t scripts/registry-migration/tests
```

Skrypty powłoki są sprawdzane `shellcheck`, workflow — `actionlint`.
