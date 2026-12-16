# Dokumentacja deweloperska HAL Service

Treść znajduje się w `content/`, konfiguracja nawigacji i motywu w `.vitepress/`. Strona deweloperska używa VitePress i języka polskiego. Komendy sprzętowe weryfikuj w kontraktach interfejsów oraz w kodzie providerów używanych przez opisywane wydanie.

## Podgląd

W katalogu głównym repozytorium uruchom:

```sh
npm --prefix docs/site ci
npm --prefix docs/site run dev
```

VitePress poda lokalny adres z bazą `/docs/`. Podgląd edycyjny obejmuje przewodniki. Wygenerowane referencje oraz archiwa są dostępne po pełnym buildzie i złożeniu drzewa Pages.

## Pełny build

Wymagania to Node 22, pnpm 9, Java 21, `rsync`, Android SDK z platformą `android-36` i ustawioną zmienną `ANDROID_HOME` lub `ANDROID_SDK_ROOT`. Potrzebna jest pełna historia Git i tagi wydań.

```sh
git fetch origin --tags
npm --prefix docs/site ci
docs/site/scripts/build-pages.sh "$PWD/.context/tmp/hal-docs-payload"
```

Katalog `site/` w wyniku to aktualna strona, a `versions/` zawiera archiwa gotowe do umieszczenia pod `/docs/versions/`. Do testu lokalnego zmontuj katalog serwera:

```sh
payload="$PWD/.context/tmp/hal-docs-payload"
preview="$PWD/.context/tmp/hal-docs-preview"
mkdir -p "$preview/docs/versions"
rsync -a "$payload/site/" "$preview/docs/"
rsync -a "$payload/versions/" "$preview/docs/versions/"
find "$preview/docs/versions" -mindepth 2 -maxdepth 2 -name index.html -printf '%h\n' \
  | xargs -r -n1 basename | sort -Vr \
  | jq -R -s 'split("\n") | map(select(length > 0))' > "$preview/docs/versions.json"
npx --yes http-server "$preview" -p 4173 -c-1 --ext html
```

Otwórz `http://localhost:4173/docs/`. Przy testowaniu archiwum otwórz także `/docs/versions/v0.0.18/sprzet/drukarki`, odśwież stronę i kliknij logo.

## Wydania i Pages

Workflow **Developer documentation** buduje stronę na PR-ach i po zmianach dokumentacji w `main`. Buduje ją też po opublikowaniu tagu lub po zakończonym sukcesem workflow **Release**. Ten ostatni przypadek obsługuje tagi wypchnięte przez `GITHUB_TOKEN`.

Bieżące przewodniki są z gałęzi `main`, a ich referencje z najnowszego stabilnego tagu osiągalnego z `main`. Dla archiwów od v0.0.18 workflow generuje TypeDoc i Dokka z kodu właściwego tagu i buduje przewodniki z tego samego tagu. Pierwszy tag poprzedza stronę, więc jego przewodniki pochodzą z gałęzi dokumentacji przy pierwszej publikacji. Raz opublikowana migawka zostaje w swoim katalogu. Przy zmianie API uaktualnij przewodniki i przykłady przed utworzeniem odpowiedniego tagu.

GitHub Pages korzysta z gałęzi `gh-pages`. Publikacja dokumentacji wymienia bieżące pliki pod `docs/`, dodaje brakujące migawki i odbudowuje indeks wersji. Demo działa pod `https://hal.duma.dev/`, a dokumentacja pod `https://hal.duma.dev/docs/`. Skrypt ponawia push, jeśli w trakcie inny workflow zaktualizował gałąź. Istniejący job publikujący demo zachowuje podkatalogi przez `keep_files: true`.

Przed automatyczną publikacją administrator repozytorium musi dodać sekret Actions `DOCS_PAGES_TOKEN` zawierający fine-grained PAT z dostępem **Contents: Read and write** wyłącznie do tego repozytorium. Token powinien należeć do uprawnionego użytkownika z potwierdzonym adresem e-mail. Push z domyślnego `GITHUB_TOKEN` nie inicjuje branchowego buildu GitHub Pages. [Konfiguracja publikacji GitHub Pages](https://docs.github.com/en/pages/getting-started-with-github-pages/configuring-a-publishing-source-for-your-github-pages-site)
