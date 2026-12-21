#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Fails if files known to Git contain data from a real home or account.
#
#   sh tools/check-personal-data.sh                  check all files in the Git index
#   sh tools/check-personal-data.sh --worktree       check the files on disk, also new ones
#   sh tools/check-personal-data.sh --message FILE   check a commit message
#
# Always checked: addresses from 192.168.x.x other than the example networks 192.168.0.x and
# 192.168.1.x, MAC addresses and complete Spotify ids.
#
# Your own terms, such as speaker names, go into the file personal-terms.txt inside the .git folder,
# one extended regular expression per line, case ignored. Git never commits files from there.

set -u
cd "$(git rev-parse --show-toplevel)" || exit 2

general='192\.168\.([2-9]|[1-9][0-9]|[12][0-9][0-9])\.[0-9]|([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}|spotify:(track|album|artist|playlist|user|episode|show):[0-9A-Za-z]{22}'
own_terms="$(git rev-parse --git-common-dir)/personal-terms.txt"

patterns=$(mktemp) || exit 2
trap 'rm -f "$patterns"' EXIT
printf '%s\n' "$general" > "$patterns"
if [ -f "$own_terms" ]; then
    # An empty line would match everything.
    tr -d '\r' < "$own_terms" | grep -v -E '^[[:space:]]*(#|$)' >> "$patterns"
fi

case "${1:-}" in
    --message) grep -n -i -E -f "$patterns" "$2" ;;
    --worktree) git grep --untracked -I -n -i -E -f "$patterns" ;;
    *) git grep --cached -I -n -i -E -f "$patterns" ;;
esac
case $? in
    0)
        echo "Personal data found (see above). Use invented examples instead." >&2
        exit 1
        ;;
    1) exit 0 ;;
    *)
        echo "The check for personal data could not run." >&2
        exit 2
        ;;
esac
