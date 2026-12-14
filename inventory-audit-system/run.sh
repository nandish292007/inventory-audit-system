#!/usr/bin/env bash
# Launcher for macOS / Linux. Usage: ./run.sh [--seed] | ./run.sh test | ./run.sh package
set -e
cd "$(dirname "$0")"

if ! command -v mvn >/dev/null 2>&1; then
  echo "Maven (mvn) was not found. Install Maven 3.8+ and JDK 17+, then run this again." >&2
  exit 1
fi

case "$1" in
  test)
    mvn -q test
    ;;
  package)
    mvn -q package -DskipTests
    echo "Built target/inventory-audit-system-1.0.0.jar"
    echo "Run it with: java -jar target/inventory-audit-system-1.0.0.jar --seed"
    ;;
  *)
    mvn -q compile exec:java -Dexec.args="$*"
    ;;
esac
