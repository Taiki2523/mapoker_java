#!/bin/sh
# テストと動作確認に必要なツールを確認する。必須が欠けたときだけ失敗する。
# Node の版は package.json に宣言がないため、依存する Vite の engines
# (^20.19.0 || >=22.12.0) を下限とし、CI と Dockerfile の 24 以外は警告する。
set -u
cd "$(dirname "$0")/.."

result=0
ok() { printf 'OK      %-10s %s\n' "$1" "$2"; }
miss() { printf 'MISSING %-10s %s\n' "$1" "$2"; result=1; }
warn() { printf 'WARN    %-10s %s\n' "$1" "$2"; }
has() { command -v "$1" >/dev/null 2>&1; }

# 必須
if has java; then
    jv=$(java -version 2>&1 | sed -n '1s/.*version "\([^"]*\)".*/\1/p')
    if [ "${jv%%.*}" = 21 ]; then ok java "$jv"
    else miss java "${jv:-unknown} (21 が必要: sudo apt install openjdk-21-jdk か sdk install java 21-tem)"; fi
else
    miss java '21 が必要: sudo apt install openjdk-21-jdk か sdk install java 21-tem'
fi

if has node; then
    nv=$(node -v 2>/dev/null); nv=${nv#v}
    major=${nv%%.*}; rest=${nv#*.}; minor=${rest%%.*}
    case "$major$minor" in *[!0-9]*|'') major=0; minor=0 ;; esac
    if [ "$major" -gt 22 ] || { [ "$major" -eq 22 ] && [ "$minor" -ge 12 ]; } \
        || { [ "$major" -eq 20 ] && [ "$minor" -ge 19 ]; }; then
        if [ "$major" -eq 24 ]; then ok node "$nv"
        else warn node "$nv (動作可。CI と Dockerfile は 24: nvm install 24)"; fi
    else
        miss node "$nv (^20.19.0 || >=22.12.0 が必要、推奨 24: nvm install 24)"
    fi
else
    miss node '24 を推奨: nvm install 24'
fi

if has npm; then
    pv=$(npm -v 2>/dev/null)
    case "${pv%%.*}" in
        ''|*[!0-9]*) miss npm "${pv:-unknown} (Node に同梱の npm を使う: nvm install 24)" ;;
        *) if [ "${pv%%.*}" -ge 7 ]; then ok npm "$pv"
           else miss npm "$pv (lockfileVersion 3 には 7 以上が必要: npm install -g npm)"; fi ;;
    esac
else
    miss npm 'Node に同梱: nvm install 24'
fi

if has python3; then ok python3 "$(python3 -V 2>&1 | cut -d' ' -f2)"
else miss python3 'sudo apt install python3'; fi

if has git; then ok git "$(git --version | cut -d' ' -f3)"
else miss git 'sudo apt install git'; fi

# 任意
if ! has docker; then
    warn docker '未導入。PostgreSQL の結合テストに必要: https://docs.docker.com/engine/install/'
elif docker info >/dev/null 2>&1; then
    ok docker "$(docker version --format '{{.Server.Version}}' 2>/dev/null)"
else
    warn docker 'デーモンに接続できない。Docker を起動する（結合テストに必要）'
fi

if has jq; then ok jq "$(jq --version 2>&1)"
else warn jq '未導入: sudo apt install jq'; fi

if has gh; then ok gh "$(gh --version | sed -n '1s/^gh version \([^ ]*\).*/\1/p')"
else warn gh '未導入: https://cli.github.com/ （sudo apt install gh）'; fi

if has codex; then ok codex "$(codex --version 2>/dev/null | sed 's/^codex-cli //')"
else warn codex '未導入: npm install -g @openai/codex'; fi

pw=mapoker-frontend/node_modules/playwright-core
if [ ! -f "$pw/browsers.json" ]; then
    warn chromium 'Playwright 未導入: cd mapoker-frontend && npm ci'
elif ! has node; then
    warn chromium 'node がないため確認できない'
else
    rev=$(node -e 'const b=require(process.argv[1]).browsers.find(x=>x.name==="chromium");console.log(b?b.revision:"")' "$PWD/$pw/browsers.json" 2>/dev/null)
    cache=${PLAYWRIGHT_BROWSERS_PATH:-${XDG_CACHE_HOME:-$HOME/.cache}/ms-playwright}
    if [ -n "$rev" ] && [ -f "$cache/chromium-$rev/INSTALLATION_COMPLETE" ]; then
        ok chromium "Playwright chromium-$rev"
    else
        warn chromium "chromium-${rev:-?} がない: cd mapoker-frontend && npx playwright install chromium"
    fi
fi

exit "$result"
