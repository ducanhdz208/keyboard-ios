#!/bin/bash
# sw.sh "<lang file scatter rounds>;..." setting...   runs two at a time
cd /work/bench; export APP=/work/bench/tapp LIMIT=590; J=$1; shift
one(){ o="$2"; IFS=';' read -ra L <<< "$1"; r=""; for j in "${L[@]}"; do x=$(JOPT="-Dtune=$o -Dwait=8" ./e2e.sh Type $j | grep -oE "^[a-z]+ [a-z]+|[0-9.]+% wrong" | paste -sd' '); r="$r | $x"; done; printf "%-46s %s\n" "$o" "$r"; }
export -f one; printf '%s\0' "$@" | xargs -0 -P 2 -I{} bash -c 'one "$0" "$1"' "$J" {}
