#!/bin/bash
# cmp.sh scatter: old app against new app on every text, with the same taps
cd /work/bench; export LIMIT=590
run(){ for j in "vi vi $1 3" "en en $1 4" "vi mix $1 8" "vi names $1 10" "vi rare $1 6" "en slang $1 6" "vi slang $1 6"; do APP=$2 ./e2e.sh Type $j | grep -E "scatter|rror|xcept|LATE" | sed "s/^/$3 /"; done; }
run $1 /work/bench/old old > /tmp/cmp_old & run $1 /work/app new > /tmp/cmp_new & wait; paste -d'\n' /tmp/cmp_old /tmp/cmp_new
