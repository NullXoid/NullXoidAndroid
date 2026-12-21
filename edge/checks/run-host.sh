#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
src=src/main/java/com/nullxoid/android/edge
java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -Xlint:-options -encoding UTF-8 -d "$classes" \
    shared/src/main/java/com/nullxoid/android/models/shared/ModelCatalog.java \
    "$src/ModelStore.java" "$src/PrivatePrompt.java" "$src/InferenceSession.java" "$src/vault/PlanTime.java" checks/PlanTimeChecks.java checks/EdgeChecks.java
java -ea -cp "$classes" com.nullxoid.android.edge.EdgeChecks
java -ea -cp "$classes" PlanTimeChecks
