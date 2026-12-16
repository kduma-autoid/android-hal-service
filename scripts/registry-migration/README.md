# Migracja paczek z GitHub Packages do Serverless Registry

Jednorazowe narzędzie z planu (§16.1). Przenosi **wszystkie** wersje paczek Maven (`dev.duma.android.hal`,
`dev.duma.android.hal.vendor`) i npm (`@kduma-autoid/*`) repozytorium `kduma-autoid/android-hal-service`
z GitHub Packages do rejestru `https://registry.caston.pl`.

Zasady bezpieczeństwa:

- Narzędzie **niczego nie usuwa i nie nadpisuje** — ani w GitHub Packages (tylko odczyt przez `gh`/GET),
  ani w rejestrze (wersje w rejestrze są niezmienne; `sreg` dostaje tylko `publish`).
- Wersja, która w rejestrze już istnieje z **inną** zawartością (inny sha256), jest raportowana jako
  `conflict` i pomijana. Nigdy nie jest „naprawiana" automatycznie.
- Każdy krok można powtórzyć. Stan trzyma katalog roboczy (`--workdir`, domyślnie `migration-work/`, w `.gitignore`): `inventory.json`,
  `downloads.json`, `manifest.json`, `plan.json`, `state.json`, `verify.json`, `report.md`.
- Tylko Python 3 (biblioteka standardowa). Brak zależności do zainstalowania.

## Wymagania na Macu

1. `python3` (3.9+), `gh`, `sreg`.
2. `gh` zalogowany z uprawnieniem odczytu paczek:
   ```bash
   gh auth login
   gh auth refresh -s read:packages
   gh auth status
   ```
   Jeśli organizacja używa SSO: w GitHub -> Settings -> Developer settings -> token używany przez `gh`
   -> *Configure SSO* -> *Authorize* dla `kduma-autoid`. Konto musi mieć dostęp do repozytorium
   `kduma-autoid/android-hal-service` (pakiety są z nim powiązane).
3. `sreg` v0.5.0 (z weryfikacją sumy kontrolnej):
   ```bash
   scripts/registry/install-sreg.sh            # instaluje do ~/.local/bin (dodaj do PATH)
   sreg --version                              # sreg 0.5.0
   ```

## Konfiguracja po stronie rejestru (panel https://registry.caston.pl, robi właściciel)

Nazwy pól mogą się nieznacznie różnić w panelu; znaczenie jest takie jak poniżej (źródło: dokumentacja
Serverless Registry, `docs/api.md`, `docs/cli-auth.md`).

### A. Logowanie do migracji (zalecane: przeglądarka, bez statycznego klucza)

Migrację uruchamia właściciel interaktywnie; nie trzeba tworzyć sekretu typu key.

1. Poświadczenie `ci-hal-service` (sekcja B: role **read** i **publish**, grants `maven` `dev.duma.android.hal:*`,
   `maven` `dev.duma.android.hal.vendor:*`, `npm` `@kduma-autoid/*`) albo inne poświadczenie z obiema rolami
   i tymi trzema grantami.
2. *Secrets -> Add a secret* typu **login** (hasło, opcjonalnie kod jednorazowy) — dodaj go do `ci-hal-service`.
3. `sreg login` (token do odczytu, 1 h; z zaznaczonym „extended validity" 24 h) oraz
   `sreg login --publish <eco>:<pakiet>@<wersja> ...` (token publikacji, 15 minut, tylko dla wymienionych wersji;
   rejestr zatwierdza go, gdy grants obejmują każdą z nich) otwierają stronę rejestru do zatwierdzenia.
   Tokeny trzymamy wyłącznie w pamięci procesu: narzędzie nigdy nie zapisuje ich na dysku ani w logach.
4. Po migracji usuń sekret `login` (lub całe poświadczenie, jeśli było tymczasowe).

Alternatywa: statyczny klucz (sekret typu key w poświadczeniu z rolami read i publish, `export REGISTRY_TOKEN='projekt:sekret'`).
Tryb statyczny działa jak dotąd; po zakończeniu usuń klucz.

### B. Poświadczenie CI z GitHub Actions (OIDC, bez sekretu w repozytorium)

1. *New credential*: `ci-hal-service`, role **read** i **publish**, te same grants co wyżej. Pierwszy sekret: „None".
2. *Secrets -> Add a secret -> GitHub Actions*: Repository `kduma-autoid/android-hal-service` (użyj „Look up" albo
   wpisz `repository_id` i `repository_owner_id` ręcznie), zostaw `pin_on_first_use`. Dodaj **trzy** wpisy:

   | Ref | Workflow | Zakres |
   |---|---|---|
   | `refs/tags/v*` | `.github/workflows/build.yml` | read + publish |
   | `refs/heads/main` | `.github/workflows/publish-vendor-aars.yml` | read + publish |
   | `refs/heads/main` | `.github/workflows/verify-registry.yml` | read |

   Wpis dla `verify-registry.yml` wymaga uruchamiania workflow z gałęzi `main`.
3. Adres w workflow musi być **identyczny** z `PUBLIC_URL` workera (audience tokenu OIDC):
   `https://registry.caston.pl`, bez końcowego `/`. Inny adres ustaw jako zmienną repozytorium `REGISTRY_URL`.
4. Jeśli rejestr nie potrafi sam ustalić projektu z claimu `repository` (błąd „ambiguous"), ustaw zmienną
   repozytorium `REGISTRY_OIDC_PROJECT=ci-hal-service`.

### C. Brak poświadczenia odczytu: CI czyta przez OIDC

Nie tworzysz statycznego poświadczenia odczytu ani sekretu `REGISTRY_READ_TOKEN`. Weryfikacja po publikacji
(`build.yml`, `publish-vendor-aars.yml`) i workflow `Verify Registry` czytają rejestr tokenem GitHub OIDC
(`_:gh.<jwt>`) z wpisów z sekcji B (zakres *read* lub *read + publish*). Świeżo opublikowane wersje mogą być widoczne
z opóźnieniem do ok. minuty (propagacja KV), więc weryfikacja czeka do 3 minut, zanim uzna wersję za brakującą.

### D. Publiczny dostęp (`hal-registry.duma.dev`)

*Public* (`/admin/public`) -> repozytorium publiczne „HAL Service Public Repository"
(host `hal-registry.duma.dev`) -> dodaj grants: `maven` `dev.duma.android.hal:*`,
`maven` `dev.duma.android.hal.vendor:*`, `npm` `@kduma-autoid/*`. Zaznacz zależności tranzytywne albo
sprawdź listę `missing` na stronie Public — publiczna paczka nie zadziała bez swoich zależności z rejestru.
Dopiero po tym ma sens test publiczny (`verify-registry.yml` z `public=true`).

## Procedura krok po kroku

Wszystko z katalogu głównego repozytorium. Katalog roboczy trzymaj **poza** repozytorium (`~/hal-migration-work`);
domyślny `migration-work/` jest w `.gitignore`. Opcja `--workdir` stoi **po** podpolecenia. Zmienne środowiskowe
(to samo czytają `sreg` i narzędzie):

```bash
export REGISTRY_URL=https://registry.caston.pl
mig() { python3 -I scripts/registry-migration/migrate.py "$1" --workdir ~/hal-migration-work "${@:2}"; }
eval "$(sreg login)"     # token do odczytu w $REGISTRY_TOKEN (zaznacz „extended validity": 24 h zamiast 1 h)
```

Drugi wariant bez `eval`: pomiń tę linię i dodawaj `--login` — narzędzie samo poprosi o token do odczytu
(raz na proces, tylko w pamięci). Wariant ze statycznym kluczem: `export REGISTRY_TOKEN='projekt:sekret'`
i import bez `--login`.

Statyczny token z `eval "$(sreg login)"` wygasa po 1 h (24 h z „extended validity"). Gdy rejestr odpowie 401, narzędzie
mówi, że token jest nieprawidłowy lub wygasł (uruchom ponownie `eval "$(sreg login)"`, zaznacz extended validity, albo
użyj `--login`, które odnawia token samo); komunikat „potrzebny grant READ" dotyczy wyłącznie odpowiedzi 403.

1. **Inwentaryzacja** (porównaj z planem §16.1: Maven 8 paczek / 46 wersji, npm 17 / 154; nowsze paczki mogą ją przekraczać):
   ```bash
   mig inventory
   ```
2. **Pobranie oryginałów** (Maven: `.pom/.aar/.jar/.module/-sources/-javadoc` i klasyfikatory z `.module`;
   npm: tarballe i packumenty z dist-tagami). Sumy `.sha1`/`integrity` ze źródła są sprawdzane przy pobieraniu.
   Kod wyjścia 1 = są problemy (wypisane); popraw je przed dalszymi krokami:
   ```bash
   mig download                       # opcjonalnie: --classifier release --classifier debug
   ```
3. **Manifest i sumy kontrolne** (sha256 każdego pliku, wznawialny):
   ```bash
   mig manifest
   ```
4. **Plan / dry-run** (tylko odczyt — GET do rejestru; pokazuje `new`, `identical`, `conflict`, `unsupported`
   oraz rozbieżności dist-tagów). Konflikty muszą zostać wyjaśnione ręcznie:
   ```bash
   mig plan
   mig import --dry-run               # lista poleceń sreg, bez ich uruchamiania
   mig import --sreg-dry-run          # opcjonalnie: rejestr waliduje deklaracje (sreg --dry-run), nic nie zapisuje
   ```
   Z `--login`: `--dry-run` nie prosi o token publikacji (tylko o token do odczytu, jeśli nie ma `$REGISTRY_TOKEN`)
   i wypisuje, jakie partie `sreg login --publish` wykonałby import; `--sreg-dry-run` wymaga tokenów publikacji
   (`sreg` waliduje deklarację w rejestrze), więc prosi o te same zatwierdzenia co prawdziwy import.
5. **Import**. Maven: jedno wywołanie `sreg maven publish` na wersję artefaktu (drzewo Maven-2 bez plików sum
   kontrolnych). npm: tarballe rosnąco wg semver, z oryginalnym dist-tagiem jako `--tag`. Przerwanie (Ctrl+C,
   awaria sieci) jest bezpieczne — uruchom ponownie to samo polecenie.

   Z logowaniem (zalecane): narzędzie porównuje hashe, zbiera wersje o statusie `new` i dzieli je na partie po
   `--login-batch` (domyślnie 20 = domyślny limit rejestru; Worker właściciela dopuszcza `MAX_PUBLISH_SCOPES=100`, ale adres
   zatwierdzenia ma najwyżej 8000 znaków, a jeden zakres to ok. 120-140 znaków po zakodowaniu, więc praktyczny limit to ok. 40-50). Przed każdą partią
   wypisuje, ile wersji obejmuje, i uruchamia `sreg login --publish maven:<grupa>:<artefakt>@<wersja> ...`
   (npm: `npm:@kduma-autoid/<nazwa>@<wersja>`): zatwierdź w przeglądarce (link wypisuje `sreg`). Token (15 minut)
   dostają wyłącznie wywołania `sreg ... publish` tej partii. Jeśli publikacja zakończy się błędem autoryzacji
   (np. token wygasł w trakcie), narzędzie raz na partię prosi o nowy token dla pozostałych wersji i kontynuuje.
   Narzędzie szacuje długość zakresów z góry i dzieli zbyt dużą partię; gdy `sreg login --publish` mimo to odmówi
   utworzenia sesji (400 / `invalid_request` / zbyt długi adres, jeszcze przed krokiem w przeglądarce), partia jest
   dzielona na pół i ponawiana (aż do pojedynczej wersji). ~200 wersji przy `--login-batch 40` to ok. 5 zatwierdzeń:
   ```bash
   mig import --login --login-batch 40
   ```
   Sekret `login` w `ci-hal-service` musi mieć zakres (scope) `read` **i** `publish` (api.md §2.4): inaczej `sreg login`
   nie wyda tokenu do odczytu lub publikacji.
   Ze statycznym kluczem: `mig import`. Świeżo opublikowana wersja bywa widoczna z opóźnieniem do ok. minuty
   (propagacja): kontrola „sreg zakończył się, ale wersji nie ma w rejestrze" oraz `verify` czekają do
   `--settle-timeout` (domyślnie 180 s) i dopiero potem uznają wersję za brakującą. Niezgodność zawartości
   (sha256, integrity) jest błędem od razu.
6. **Weryfikacja źródło <-> rejestr** (sha256 każdego pliku Maven, wszystkie wersje w `maven-metadata.xml`,
   `dist.integrity` i dist-tagi npm; `--deep` pobiera także każdy tarball z rejestru):
   ```bash
   mig verify --deep      # przy --login dodaj --login, gdy nie ma $REGISTRY_TOKEN
   ```
7. **Raport kompletności** (Markdown, po polsku): `migration-work/report.md`.
   ```bash
   mig report
   ```
8. Gdy `verify` kończy się kodem 0 i raport nie ma pozycji w „Wymagają uwagi": ustaw publiczny dostęp (sekcja D),
   uruchom w GitHub Actions workflow **Verify Registry** z gałęzi `main` (z `public=true`), a dopiero potem przełącz wydania
   (zob. `docs/spec/distribution.md`, „Przełączenie"). Usuń sekret `login` / klucz z sekcji A.

## Błąd sumy kontrolnej źródła

Plik, którego suma (`.sha1` z GitHub albo `integrity`/`shasum` npm) się nie zgadza, **nie jest zapisywany** w drzewie
pobranych plików, nie trafia do manifestu i nie jest publikowany: ląduje w `migration-work/quarantine/`, a cała
wersja dostaje status `integrity_failed` (`downloads.json`, `manifest.json`, `state.json`). `plan` i `import` ją odrzucają
(kod wyjścia 1), `verify` zgłasza problem, `report` wymienia ją w „Wymagają uwagi". Kolejne `download` pobiera plik
ponownie (plik z cache jest ponownie sprawdzany); gdy źródło jest już poprawne, uruchom `manifest` i `import`.

## Znane ograniczenia

- Wersje `-SNAPSHOT` i wersje npm z metadanymi budowy (`+x`) są odrzucane przez rejestr — narzędzie je zgłasza
  jako `unsupported` i pomija.
- Czas publikacji w rejestrze to czas migracji (rejestr nie pozwala go zmienić wstecz).
- Wersja npm ma jeden dist-tag. Gdy źródło ma kilka tagów na tej samej wersji, `plan` ostrzega, a `verify`
  pokaże brakujące tagi; `latest` i `next` rejestr wylicza sam (najwyższa wersja stabilna / prerelease).
  Tagów nie da się zmienić po publikacji.
- GitHub Packages Maven nie udostępnia listy plików wersji: narzędzie pobiera `.pom`, `.module`, `.aar`, `.jar`,
  `-sources.jar`, `-javadoc.jar` oraz pliki wymienione w `.module`. Inne klasyfikatory dodaj przez `--classifier`.
- Rozwiązywanie konfliktu (np. błędnie opublikowana wersja w rejestrze) wymaga roli admin/delete i
  `sreg delete` — to **świadoma, ręczna** decyzja właściciela; narzędzie tego nie robi.

## Testy narzędzia

```bash
python3 -I -m unittest discover -s scripts/registry-migration/tests -t scripts/registry-migration/tests -v
```

Testy używają atrapowych `gh`, `sreg` i HTTP (wstrzykiwanych zależności); nie łączą się z żadną siecią.
