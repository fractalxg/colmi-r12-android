#!/usr/bin/env bash
set -euo pipefail
root="$PWD"
branch="screenshots-history"
work="$(mktemp -d)"
origin="$(git remote get-url origin)"
auth="$(git config --get http.https://github.com/.extraheader)"
git -C "$work" init -q -b "$branch"
git -C "$work" remote add origin "$origin"
git -C "$work" config http.https://github.com/.extraheader "$auth"
git -C "$work" config user.name 'github-actions[bot]'
git -C "$work" config user.email '41898282+github-actions[bot]@users.noreply.github.com'
for attempt in {1..6}; do
  if git -C "$work" ls-remote --exit-code --heads origin "$branch" >/dev/null; then
    git -C "$work" fetch -q origin "$branch"
    git -C "$work" reset --hard FETCH_HEAD
  fi
  python3 gallery/publish.py "$root/gallery-output" "$root/gallery/site" "$work"
  git -C "$work" add -A
  if git -C "$work" diff --cached --quiet; then exit 0; fi
  git -C "$work" commit -qm "Galeria de $(git rev-parse HEAD)"
  if git -C "$work" push origin "HEAD:refs/heads/$branch"; then exit 0; fi
  sleep "$attempt"
done
exit 1
