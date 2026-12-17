#!/usr/bin/env bash
set -euo pipefail

# Run from a checkout of the existing gh-pages branch. The caller supplies Git
# credentials. Use fast-forward pushes and reapply only docs/ after contention.
payload=$(realpath "${1:?Provide the built documentation payload directory}")
pages_ref=origin/gh-pages
test -s "$payload/site/index.html"

for attempt in 1 2 3; do
  git fetch origin refs/heads/gh-pages:refs/remotes/origin/gh-pages
  git reset --hard "$pages_ref"
  test -s index.html
  test -s CNAME

  # Preserve archives, the demo at the branch root and any PR previews.
  mkdir -p docs/versions
  rsync -a --delete --exclude='/versions/' --exclude='/versions.json' "$payload/site/" docs/
  for snapshot in "$payload"/versions/v*/; do
    [[ -d "$snapshot" ]] || continue
    version=$(basename "$snapshot")
    [[ "$version" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]] || exit 1
    if [[ ! -f "docs/versions/$version/index.html" ]]; then
      rsync -a "$snapshot" "docs/versions/$version/"
    fi
  done
  find docs/versions -mindepth 2 -maxdepth 2 -name index.html -printf '%h\n' |
    sed 's#^docs/versions/##' | sort -Vr |
    jq -R -s 'split("\n") | map(select(test("^v[0-9]+\\.[0-9]+\\.[0-9]+$")))' > docs/versions.json

  git add -A -- docs
  if git diff --cached --quiet; then
    exit 0
  fi
  git commit -m "Publish HAL developer documentation"
  if git push origin HEAD:refs/heads/gh-pages; then
    exit 0
  fi
  sleep "$attempt"
done

echo 'Could not update gh-pages.' >&2
exit 1
