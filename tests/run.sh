#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
D=$(mktemp -d)
trap 'rm -rf "$D"' EXIT
javac -d "$D" app/src/main/java/it/nightstack/camera2lab/ProbeMath.java tests/ProbeMathTest.java
java -cp "$D" it.nightstack.camera2lab.ProbeMathTest
