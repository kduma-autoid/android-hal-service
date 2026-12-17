# HAL Service developer documentation

English-language guides live in `content/`. VitePress navigation and theme files live in `.vitepress/`. Verify hardware commands against the interface contracts and the providers shipped in the documented release.

## Local editing

From the repository root, run the following commands.

```sh
npm --prefix docs/site ci
npm --prefix docs/site run dev
```

VitePress prints the local URL under `/docs/`. The dev server previews the guides. Generated references and release archives are available after a full build and local assembly of the Pages tree.

## Hardware catalog

Both `npm run dev` and `npm run build` regenerate Hardware before starting VitePress. Run `npm run hardware` in this directory after editing Kotlin or a hardware example, and `npm test` to check descriptor extraction. The local source defaults to the repository root. The Pages build sets `HAL_SOURCE` to a worktree at the release tag. This keeps plugin availability, SDK versions and source links aligned with each archive.

- Edit examples in `hardware/<interfaceId or pluginId>.md`. The build combines these optional fragments with generated pages and navigation. It replaces `content/hardware/` on every run.
- `scripts/hardware-catalog.mjs` reads Kotlin syntax trees in `plugins/**/src/main/`. Contract-only plugins appear alongside their interface. Demo plugins and the demo interface are excluded. The Sunmi section mirrors the folders above each module under `plugins/sunmi/`. Keep direct children such as SS2222 at the top level. The build checks the registrations in `HalService.kt` and validates interface bindings and feature keys.
- Current sources use `generated/hal/catalog.json` for operation metadata. Regenerate contracts after editing annotations with `./gradlew validateHalDescriptors`. Verify schemas with `node scripts/contracts/forms/verify.mjs` after installing the form builder dependencies.
- Releases without a catalog use the historical Kotlin reader. It parses legacy JSON example strings and computes scanner examples from settings tables in the same tag.
- The reader supports the descriptor constructors and helper patterns used by this repository. Extend it and its tests for new computed metadata, inheritance patterns or method factories. It cannot discover external APKs or determine device availability. Use `system.describe` on the device for that.
- Use `__HAL_VERSION__` in Markdown for versioned package coordinates and repository links. VitePress substitutes the selected release before highlighting code.

## Full build

The build uses Node 22, pnpm 9, Java 21, `rsync`, and the Android SDK platform `android-36`. Configure `ANDROID_HOME` or `ANDROID_SDK_ROOT` and use a checkout with the full Git history and release tags.

```sh
git fetch origin --tags
npm --prefix docs/site ci
docs/site/scripts/build-pages.sh "$PWD/.context/tmp/hal-docs-payload"
```

The resulting `site/` directory holds the current documentation. The `versions/` directory holds archives for `/docs/versions/`. To preview both locally, assemble the server root as follows.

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

Open `http://localhost:4173/docs/`. To check an archive deep link, open `/docs/versions/v0.0.18/hardware/interfaces/printer`, reload the page, and click the logo.

## Releases and Pages

The **Developer documentation** workflow builds on pull requests, documentation changes on `main`, tag pushes, and successful **Release** workflow runs. The last trigger handles tags pushed by `GITHUB_TOKEN`.

The current site combines guides from `main` with API references from the latest stable tag reachable from `main`. Starting with v0.0.18, the workflow builds each archive from the guides and sources at the corresponding tag. For tags that predate the site, the first publication supplies the guides and reads the hardware catalog and API references from each tag. Published archives stay at their original paths. Update guides and examples before tagging a release that changes the API.

GitHub Pages serves the `gh-pages` branch. The documentation publisher replaces the current site under `docs/`, adds missing archives, and updates the version index. The demo is at `https://hal.duma.dev/` and the documentation is at `https://hal.duma.dev/docs/`. The script retries its push if another workflow updates the branch. The existing demo publisher preserves subdirectories with `keep_files: true`.

Before enabling automated publishing, a repository administrator must add the Actions secret `DOCS_PAGES_TOKEN`. Use a fine-grained PAT with **Contents: Read and write** access to this repository only, owned by an authorized user with a verified email address. Pushes made with the default `GITHUB_TOKEN` do not trigger branch-based GitHub Pages builds. [GitHub Pages publishing source](https://docs.github.com/en/pages/getting-started-with-github-pages/configuring-a-publishing-source-for-your-github-pages-site)
