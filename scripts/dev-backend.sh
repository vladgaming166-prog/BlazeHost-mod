#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../backend"
if [[ ! -d node_modules ]]; then
  npm install
fi
export PORT="${PORT:-8787}"
exec npx tsx src/index.ts
