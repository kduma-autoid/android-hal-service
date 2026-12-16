# Migracja paczek z GitHub Packages do Serverless Registry

Jednorazowe narzędzie z planu (§16.1). Przenosi **wszystkie** wersje paczek Maven (`dev.duma.android.hal`,
`dev.duma.android.hal.vendor`) i npm (`@kduma-autoid/*`) repozytorium `kduma-autoid/android-hal-service`
z GitHub Packages do rejestru `https://registry.caston.pl`.

Zasady bezpieczeństwa:

- Narzędzie **niczego nie usuwa i nie nadpisuje** — ani w GitHub Packages (tylko odczyt przez `gh`/GET),
  ani w rejestrze (wersje w rejestrze są niezmienne; `sreg` dostaje tylko `publish`).
- Wersja, która w rejestrze już istnieje z **inną** zawartością (inny sha256), jest raportowana jako
  `conflict` i pomijana. Nigdy nie jest „naprawiana" automatycznie.
- Każdy krok można powtórzyć. Stan trzyma katalog roboczy (`migration-work/`): `inventory.json`,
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

### A. Poświadczenie do migracji (statyczne, tymczasowe)

1. *Credentials -> New credential*: nazwa `migration-hal`, role **read** i **publish**.
2. Uprawnienia (grants) dla pakietów:
   - `maven` / `dev.duma.android.hal:*` (wszystkie wersje)
   - `maven` / `dev.duma.android.hal.vendor:*`
   - `npm` / `@kduma-autoid/*`
3. *Secrets -> Add a secret* typu **key** (domyślny). Skopiuj token w formacie `projekt:sekret`.
4. Po zakończeniu migracji i weryfikacji usuń to poświadczenie.

Odczyt (`read`) jest potrzebny, żeby narzędzie porównywało sumy kontrolne z tym, co już jest w rejestrze.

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

Wszystko z katalogu głównego repozytorium. Zmienne środowiskowe (to samo czytają `sreg` i narzędzie):

```bash
export REGISTRY_URL=https://registry.caston.pl
export REGISTRY_TOKEN='migration-hal:SEKRET'      # poświadczenie A
alias mig='python3 -I scripts/registry-migration/migrate.py'
```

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
5. **Import**. Maven: jedno wywołanie `sreg maven publish` na wersję artefaktu (drzewo Maven-2 bez plików sum
   kontrolnych). npm: tarballe rosnąco wg semver, z oryginalnym dist-tagiem jako `--tag`. Przerwanie (Ctrl+C,
   awaria sieci) jest bezpieczne — uruchom ponownie to samo polecenie:
   ```bash
   mig import
   ```
6. **Weryfikacja źródło <-> rejestr** (sha256 każdego pliku Maven, wszystkie wersje w `maven-metadata.xml`,
   `dist.integrity` i dist-tagi npm; `--deep` pobiera także każdy tarball z rejestru):
   ```bash
   mig verify --deep
   ```
7. **Raport kompletności** (Markdown, po polsku): `migration-work/report.md`.
   ```bash
   mig report
   ```
8. Gdy `verify` kończy się kodem 0 i raport nie ma pozycji w „Wymagają uwagi": ustaw publiczny dostęp (sekcja D),
   uruchom w GitHub Actions workflow **Verify Registry** (z `public=true`), a dopiero potem przełącz wydania
   (zob. `docs/spec/distribution.md`, „Przełączenie"). Usuń poświadczenie A.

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
