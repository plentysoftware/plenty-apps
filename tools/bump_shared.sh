#!/usr/bin/env bash
# Moves every Plenty app to the same plenty-apps commit (the newest on main), so they all share one copy of the
# shared code. Run from a folder with the app repos side by side:
#
#     plenty-apps/tools/bump_shared.sh            # every app found next to plenty-apps
#     plenty-apps/tools/bump_shared.sh plenty-notes plenty-wallet
#
# Each app gets one commit, "Shared code up to date", pushed to main. Nothing is released by this alone.
set -euo pipefail
here=$(cd "$(dirname "$0")/../.." && pwd)
apps=("$@")
if [ ${#apps[@]} -eq 0 ]; then
  for d in "$here"/plenty-*/; do
    d=$(basename "$d")
    [ "$d" = plenty-apps ] && continue
    [ -e "$here/$d/plenty-apps/.git" ] || [ -e "$here/$d/android/plenty-apps/.git" ] || continue
    apps+=("$d")
  done
fi
newest=$(git -C "$here/plenty-apps" ls-remote origin refs/heads/main | cut -f1)
echo "plenty-apps main is $newest"
for a in "${apps[@]}"; do
  sub=plenty-apps
  [ -e "$here/$a/android/plenty-apps/.git" ] && sub=android/plenty-apps
  (
    cd "$here/$a"
    git pull -q --rebase
    git -C "$sub" fetch -q origin
    git -C "$sub" checkout -q "$newest"
    if git diff --quiet -- "$sub"; then
      echo "$a: already up to date"
    else
      git add "$sub"
      git -c user.name="D Plenty" -c user.email="d-plenty@users.noreply.github.com" commit -qm "Shared code up to date"
      git push -q origin main
      echo "$a: moved to ${newest:0:7}"
    fi
  )
done
