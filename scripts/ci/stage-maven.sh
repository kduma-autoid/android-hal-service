#!/usr/bin/env bash
# Generating Javadoc for every Android variant in one Gradle JVM can exhaust a runner.
# Let Gradle select publishable modules, then release each JVM after a batch.
set -euo pipefail
gradle=(./gradlew --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process)
task=publishAllPublicationsToRegistryStagingRepository
plan=$("${gradle[@]}" --console=plain --dry-run "$task")
mapfile -t tasks < <(awk -v suffix=":$task" '$1 ~ ("^:.*" suffix "$") {print $1}' <<< "$plan")
(( ${#tasks[@]} )) || { echo "Gradle found no Maven publications" >&2; exit 1; }
for ((i=0; i<${#tasks[@]}; i+=12)); do
  "${gradle[@]}" "${tasks[@]:i:12}"
done
