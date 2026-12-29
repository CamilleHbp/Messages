#!/usr/bin/env bash
set -eu
version=$1
[[ $version =~ ^(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$ ]] || exit 1
code=$((BASH_REMATCH[1] * 1000000 + BASH_REMATCH[2] * 1000 + BASH_REMATCH[3]))
((code > 0 && code <= 2100000000)) || exit 1
echo "$code"
