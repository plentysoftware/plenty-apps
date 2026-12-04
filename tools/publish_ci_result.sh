#!/usr/bin/env bash
# Saves a short build report to the ci-results branch: what was built, whether it passed, and the errors.
# Usage: publish_ci_result.sh <kind> <status> <build.log> [extra files...]
# CI_RESULTS_REMOVE="old-folder other-folder" also removes those folders from the branch (results of checks that are
# gone or renamed). Plain folder names only.
set -u
kind="$1"; status="$2"; log="$3"; shift 3
work=$(mktemp -d)
cd "$work" || exit 0
git init -q
git remote add origin "https://x-access-token:${GITHUB_TOKEN:-${GH_TOKEN:-}}@github.com/${GITHUB_REPOSITORY}.git"
if git fetch -q --depth 1 origin ci-results 2>/dev/null; then git checkout -q -b ci-results FETCH_HEAD; else git checkout -q --orphan ci-results; fi
mkdir -p "$kind"
report="$kind/latest.md"
{
  echo "# $kind: $status"
  echo
  echo "- commit: ${GITHUB_SHA}"
  echo "- ref: ${GITHUB_REF_NAME}"
  echo "- run: ${GITHUB_SERVER_URL}/${GITHUB_REPOSITORY}/actions/runs/${GITHUB_RUN_ID}"
  echo "- time: $(date -u +%FT%TZ)"
  echo
  echo "## Errors"
  echo '```'
  grep -E "^e: |error:|FAILURE|What went wrong|Execution failed|Unresolved reference|Compilation error" -A4 "$GITHUB_WORKSPACE/$log" 2>/dev/null | head -400
  echo '```'
  echo "## End of the log"
  echo '```'
  tail -120 "$GITHUB_WORKSPACE/$log" 2>/dev/null
  echo '```'
} > "$report"
for extra in "$@"; do
  if [ -d "$GITHUB_WORKSPACE/$extra" ]; then
    # A folder (screenshots): replace the old one completely.
    rm -rf "$kind/$(basename "$extra")"
    cp -r "$GITHUB_WORKSPACE/$extra" "$kind/$(basename "$extra")"
  elif [ -f "$GITHUB_WORKSPACE/$extra" ]; then
    cp "$GITHUB_WORKSPACE/$extra" "$kind/$(basename "$extra")"
  fi
done
drop_old() {
  for old in ${CI_RESULTS_REMOVE:-}; do
    case "$old" in */*|*..*|.*|"") continue ;; esac
    [ "$old" = "$kind" ] && continue
    rm -rf "$old"
  done
}
drop_old
git add -A
crashed=0
grep -q "^- CRASH" "$kind/report.md" 2>/dev/null && crashed=1
git -c user.name="Plenty CI" -c user.email="ci@users.noreply.github.com" commit -q -m "$kind $status ${GITHUB_SHA:0:9}" || exit $crashed
if [ "${CI_RESULTS_FRESH:-}" = "1" ]; then
  # Screenshots are big: keep the branch to a single commit so it doesn't grow with every run.
  git checkout -q --orphan fresh
  git -c user.name="Plenty CI" -c user.email="ci@users.noreply.github.com" commit -q -m "$kind $status ${GITHUB_SHA:0:9}"
  git push -q -f origin HEAD:ci-results || true
else
  # two checks finishing together (debug and release): the second puts its folder on top of the first's push
  saved=$(mktemp -d)
  cp -r "$kind" "$saved/"
  for _ in 1 2 3 4; do
    git push -q origin HEAD:ci-results && break
    sleep $((RANDOM % 10 + 3))
    git fetch -q --depth 1 origin ci-results || break
    git checkout -q -B ci-results FETCH_HEAD
    rm -rf "$kind"
    cp -r "$saved/$kind" "$kind"
    drop_old
    git add -A
    git -c user.name="Plenty CI" -c user.email="ci@users.noreply.github.com" commit -q -m "$kind $status ${GITHUB_SHA:0:9}" || break
  done
fi
# a crash on any screen fails the check, so it can't be missed
if [ "$crashed" = 1 ]; then
  echo "::error::The app crashed during the screen check: see $kind/report.md on the ci-results branch"
  exit 1
fi
