#!/usr/bin/env bash
# Builds every artifact the E2E suite needs, then runs it.
#
#   ./run.sh                      # build backend + notification-service jars, React deps, run all E2E tests
#   SKIP_BUILD=1 ./run.sh         # reuse the jars already in */target
#   ./run.sh -De2e.apps=container # extra Maven args are passed through (apps as Docker containers)
#   ./run.sh -De2e.headless=false # watch the browsers
#   ./run.sh -De2e.excludedGroups=known-bug # skip tests tagged as quarantined
#
# Needs: JDK 25, Maven 3.9+, Docker, Node 24 (on PATH, or NODE_DIR=/path/to/node/bin).
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/.." && pwd)"

if [[ -n "${NODE_DIR:-}" ]]; then
  export PATH="$NODE_DIR:$PATH"
fi
node_major="$(node -p 'process.versions.node.split(".")[0]')"
if (( node_major < 24 )); then
  echo "Node 24+ required (found $(node -v)). Set NODE_DIR=/path/to/node24/bin" >&2
  exit 1
fi
node_dir="$(dirname "$(command -v node)")"

if [[ -z "${SKIP_BUILD:-}" ]]; then
  echo "==> backend jar"
  (cd "$root/backend" && mvn -B -q -DskipTests package)
  echo "==> notification-service jar"
  (cd "$root/notification-service" && mvn -B -q -DskipTests package)
fi

if [[ ! -d "$root/frontend/react/node_modules" ]]; then
  echo "==> React dependencies"
  (cd "$root/frontend/react" && npm ci)
fi

echo "==> Playwright browser (no-op when already installed)"
(cd "$here" && mvn -B -q test-compile exec:java -Dexec.args="install chromium")

echo "==> E2E tests"
cd "$here"
exec mvn -B verify -De2e.node.dir="$node_dir" "$@"
