#!/bin/bash
# run_all.sh <scatter> [show]: every text, new app
S=${1:-28}; export LC_ALL=C.UTF-8 LIMIT=590; cd /work/bench; [ -n "$KEEP" ] || rm -rf e2e-53d9e5; ./e2e.sh Smoke "vi:a_" >/dev/null
printf '%s\0' "vi vi $S 3" "en en $S 4" "vi mix $S 8" "vi names $S 10" "vi rare $S 6" "vi slang $S 6" "vi compound $S 4" "en slang $S 6" "en compound $S 4" | xargs -0 -P 2 -I{} bash -c './e2e.sh Type $0 '"$2"' | grep -v "^$" | cut -c1-'"${WIDE:-400}" {} 
