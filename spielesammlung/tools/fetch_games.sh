#!/bin/bash
# Holt den Code aller Spiele aus ihren Branches nach spielesammlung/gamesrc/<ordner>.
# Aufruf aus dem Hauptordner des Repos (wie in GitHub Actions).
set -e
rm -rf spielesammlung/gamesrc && mkdir -p spielesammlung/gamesrc
grep -v '^#' spielesammlung/games.txt | while IFS='|' read -r dir branch rest; do
  dir=$(echo $dir); branch=$(echo $branch)
  [ -z "$dir" ] && continue
  if git fetch -q --depth=1 origin "$branch" 2>/dev/null; then ref=FETCH_HEAD; used=$branch
  else git fetch -q --depth=1 origin main; ref=FETCH_HEAD; used=main; fi
  git archive "$ref" "$dir" | tar -x -C spielesammlung/gamesrc
  echo "$dir|$used|$(git rev-parse --short $ref)" >> spielesammlung/gamesrc/quellen.txt
  echo "$dir aus $used"
done
