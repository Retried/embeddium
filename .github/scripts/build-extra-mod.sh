#!/usr/bin/env bash
# Builds the 1.19.2 Forge jar of a Stonecutter mod (SodiumExtras, SodiumDynamicLights) checked out in $1 and puts it
# into this repo's extra-mods-1.19.2/ as $2-<version>.jar, where the compat test loads it (build.gradle.kts, extraModsDir).
#
# Those projects build every Minecraft version at once and some targets need a library that is only built locally
# (Sodium Options API), so the copy built here keeps only the 1.19.2 Forge target and the target the sources are
# written for, without that library. Nothing is committed back.
set -uo pipefail
set -e

src="$1"
name="$2"
out="$(pwd)/extra-mods-1.19.2"
target="1.19.2-forge"

if [ ! -d "$src/versions/$target" ]; then
  echo "::warning title=$name not tested::$src has no $target target (yet): the compat test runs without $name"
  exit 0
fi

# The mods compile against this Embeddium (local:embeddium:0.3.32+mc1.19.2 from ../sodium-options-api/dist, next to
# the checkout): the public 1.19.2 releases predate the options API they use
embeddium_jar="$(ls build/libs/embeddium-*.jar 2>/dev/null | grep -vE -- '-(sources|slim)\.jar$' | head -n 1 || true)"
if [ -z "$embeddium_jar" ]; then
  ./gradlew assemble
  embeddium_jar="$(ls build/libs/embeddium-*.jar | grep -vE -- '-(sources|slim)\.jar$' | head -n 1)"
fi
dist="$(dirname "$src")/sodium-options-api/dist"
mkdir -p "$dist"
cp "$embeddium_jar" "$dist/embeddium-0.3.32+mc1.19.2.jar"

cd "$src"
vcs="$(sed -n 's/^val vcsTarget = "\(.*\)"/\1/p' settings.gradle.kts)"
# multi-line lists: collapse first, then replace
python3 - "$vcs" "$target" <<'PY'
import re, sys
vcs, target = sys.argv[1], sys.argv[2]
s = open("settings.gradle.kts").read()
s = re.sub(r"val targets = listOf\([^)]*\)", f'val targets = listOf("{vcs}", "{target}")', s, flags=re.S)
open("settings.gradle.kts", "w").write(s)
PY
sed -i -E 's/^deps\.(compile_mods|dev_mods_client)=.*local:.*/deps.\1=/' "versions/$vcs/gradle.properties"

chmod +x gradlew
log="$(mktemp)"
if ! ./gradlew ":$target:build" --no-daemon -Pdev.mods=false 2>&1 | tee "$log"; then
  # Actions logs are hard to reach from outside: put the reason into an annotation too
  reason=$( (grep -E -A12 'What went wrong' "$log"; grep -E 'error:' "$log") | head -n 40 | cut -c1-300 | sed ':a;N;$!ba;s/\n/%0A/g')
  echo "::error title=Building $name failed::$reason"
  exit 1
fi

mkdir -p "$out"
jar="$(ls "versions/$target/build/libs/"*.jar | grep -v -- '-sources.jar' | head -n 1)"
version="$(basename "$jar" .jar | sed -E 's/^[^-]+-//' | tr '-' '_')"
cp "$jar" "$out/$name-$version.jar"
echo "Built $name for the compat test: $out/$name-$version.jar"
