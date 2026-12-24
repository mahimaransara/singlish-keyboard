#!/bin/bash
# Puts files on the draft release "ios-trial". Drafts are seen only by people who can write to the repository.
set -eu
files=(); for f in "$@"; do [ -f "$f" ] && files+=("$f"); done
find() { gh api "repos/$GITHUB_REPOSITORY/releases?per_page=100" --jq '[.[] | select(.draft and .name == "iOS trial")][0].id // empty'; }
id=$(find)
if [ -z "$id" ]; then
  id=$(gh api -X POST "repos/$GITHUB_REPOSITORY/releases" -f tag_name=ios-trial -f name="iOS trial" -F draft=true -F prerelease=true --jq .id)
fi
for f in "${files[@]}"; do
  name=$(basename "$f")
  old=$(gh api "repos/$GITHUB_REPOSITORY/releases/$id/assets?per_page=100" --jq ".[] | select(.name == \"$name\") | .id")
  for a in $old; do gh api -X DELETE "repos/$GITHUB_REPOSITORY/releases/assets/$a"; done
  curl -sSf -X POST -H "Authorization: Bearer $GH_TOKEN" -H "Content-Type: application/octet-stream" \
    --data-binary @"$f" "https://uploads.github.com/repos/$GITHUB_REPOSITORY/releases/$id/assets?name=$name" > /dev/null
  echo "kept $name"
done
