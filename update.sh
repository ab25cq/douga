#!/bin/sh
set -eu
cd "$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"

git config --local user.email ab25cq@gmail.com
git config --local user.name ab25cq

remote=main
url=git@github.com:ab25cq/douga.git
if git remote get-url "$remote" >/dev/null 2>&1; then
    git remote set-url "$remote" "$url"
else
    git remote add "$remote" "$url"
fi

git add .
if ! git diff --cached --quiet; then
    git commit -m "${1:-Update 簡単動画編集}"
fi
git fetch "$remote"
if git show-ref --verify --quiet "refs/remotes/$remote/main"; then
    git merge --no-edit --allow-unrelated-histories "$remote/main"
fi
git push -u "$remote" HEAD:main

