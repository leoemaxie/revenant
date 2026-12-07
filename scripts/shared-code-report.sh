#!/usr/bin/env bash
# Reports how much Kotlin is shared across platforms. Counts non blank, non comment lines.
# Shared = commonMain in :core, :presentation and :ui. Platform = everything under apps/ and adapters/ plus any other
# source set.
set -euo pipefail
cd "$(dirname "$0")/.."

count() {
  # Prints the number of code lines in the given files, skipping blanks, comments and imports.
  if [ "$#" -eq 0 ]; then echo 0; return; fi
  cat "$@" | grep -Ev '^[[:space:]]*($|//|/\*|\*|import |package )' | wc -l | tr -d ' '
}

mapfile -t shared < <(find core presentation ui -path '*/commonMain/*' -name '*.kt' 2>/dev/null | sort)
mapfile -t platform < <(find apps adapters -name '*.kt' -not -path '*/build/*' -not -path '*/src/test/*' 2>/dev/null | sort)
mapfile -t platform_ui < <(find ui -name '*.kt' -not -path '*/commonMain/*' -not -path '*/commonTest/*' \
  -not -path '*/desktopTest/*' -not -path '*/build/*' 2>/dev/null | sort)

s=$(count "${shared[@]}")
p=$(count "${platform[@]}" "${platform_ui[@]}")
total=$((s + p))

printf 'shared (core + ui commonMain): %s lines in %s files\n' "$s" "${#shared[@]}"
printf 'platform (apps/*, adapters/*): %s lines in %s files\n' "$p" "$((${#platform[@]} + ${#platform_ui[@]}))"
if [ "$total" -gt 0 ]; then
  awk -v s="$s" -v t="$total" 'BEGIN { printf "shared share: %.1f%%\n", 100 * s / t }'
fi
