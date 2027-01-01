#!/bin/sh
# Prints the scores of the results in a folder, and the results themselves so that they can be copied from the log.
set -eu
folder=$1
here=$(dirname "$0")
for set in unseen layouts test real photos dev; do
  results=$(ls "$folder"/*"$set".json "$folder"/"$set"-*.json 2>/dev/null | sort -u || true)
  [ -n "$results" ] && [ -f "benchmark/$set/truth.json" ] || continue
  echo "== $set"
  # shellcheck disable=SC2086
  python3 "$here/score.py" "benchmark/$set" $results --each
done
for file in "$folder"/*.json; do
  echo "RESULT $(basename "$file") $(gzip -9 -c "$file" | base64 | tr -d '\n')"
done
