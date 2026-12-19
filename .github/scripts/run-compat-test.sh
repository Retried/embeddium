#!/usr/bin/env bash
# Runs the game tests with the Valhelsia mods and stops as soon as the game writes a crash report.
# Without this a mod loading error leaves the client sitting on the error screen until the job timeout.
set -u
LIMIT=${COMPAT_TEST_LIMIT:-1200}

rm -rf run/crash-reports
./gradlew runGameTestCiClient -Pembeddium.compat_test > gradle-output.log 2>&1 &
gradle_pid=$!
tail -n +1 -f gradle-output.log --pid=$gradle_pid &

elapsed=0
while kill -0 "$gradle_pid" 2>/dev/null; do
  if compgen -G "run/crash-reports/*.txt" > /dev/null; then
    echo "::error::Minecraft wrote a crash report, stopping the game"
    sleep 5
    pkill -9 java || true
    exit 1
  fi
  if [ "$elapsed" -ge "$LIMIT" ]; then
    echo "::error::Game tests did not finish in $LIMIT seconds, stopping the game"
    pkill -9 java || true
    exit 1
  fi
  sleep 5
  elapsed=$((elapsed + 5))
done
wait "$gradle_pid"
