#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/jdk-25}"
./gradlew :core:test :relay:test --console=plain
cd backend
if [[ ! -d node_modules ]]; then
  npm install
fi
npm test
