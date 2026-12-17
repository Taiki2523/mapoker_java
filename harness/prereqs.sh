#!/bin/sh
# テストと動作確認に必要なツールを確認する。必須が欠けたときだけ失敗する。
# Node の版は package.json に宣言がないため、ローカルのチェックが動かすツール
# (package-lock の vite、vitest など) の engines をすべて満たすことを必須とし、
# CI と Dockerfile の 24 以外は警告する。
set -u
cd "$(dirname "$0")/.."

result=0
ok() { printf 'OK      %-10s %s\n' "$1" "$2"; }
miss() { printf 'MISSING %-10s %s\n' "$1" "$2"; result=1; }
warn() { printf 'WARN    %-10s %s\n' "$1" "$2"; }
has() { command -v "$1" >/dev/null 2>&1; }

# 必須
jdk_hint='JDK 21 が必要: sudo apt install openjdk-21-jdk か sdk install java 21-tem'
# mapoker-backend/mvnw と同じく JAVA_HOME を優先し、なければ PATH の java を使う。
if [ -n "${JAVA_HOME-}" ]; then
    javacmd=$JAVA_HOME/bin/java; javaccmd=$JAVA_HOME/bin/javac; jsrc="JAVA_HOME=$JAVA_HOME"
else
    javacmd=$(command -v java 2>/dev/null || true)
    if [ -n "$javacmd" ] && real=$(readlink -f "$javacmd" 2>/dev/null); then javacmd=$real; fi
    javaccmd=${javacmd%/*}/javac; jsrc=PATH
fi
if [ -z "$javacmd" ] || [ ! -x "$javacmd" ]; then
    miss java "java がない ($jsrc)。$jdk_hint"
else
    jv=$("$javacmd" -version 2>&1 | sed -n '1s/.*version "\([^"]*\)".*/\1/p')
    if [ "${jv%%.*}" != 21 ]; then
        miss java "${jv:-unknown} ($javacmd)。$jdk_hint"
    elif [ ! -x "$javaccmd" ]; then
        miss java "$jv だが javac がない ($javaccmd、JRE のみ)。$jdk_hint"
    else
        ok java "$jv"
    fi
fi

if has node; then
    nv=$(node -v 2>/dev/null); nv=${nv#v}
    # 失敗したパッケージと engines を「名前 範囲」で 1 行ずつ出す。空なら満たしている。
    bad=$(node -e '
const lock = require(process.argv[1]);
const tools = ["vite", "vitest", "eslint", "@vitejs/plugin-react", "typescript", "@playwright/test"];
const v = process.versions.node.split(".").map(Number);
const cmp = (a) => { for (let i = 0; i < 3; i++) if (v[i] !== (a[i] || 0)) return v[i] - (a[i] || 0); return 0; };
const one = (c) => {
  const m = c.trim().match(/^(\^|>=|~)?v?(\d+)(?:\.(\d+))?(?:\.(\d+))?$/);
  if (!m) throw new Error("未対応の範囲: " + c);
  const a = [+m[2], +(m[3] || 0), +(m[4] || 0)];
  if (m[1] === ">=") return cmp(a) >= 0;
  if (m[1] === "~") return cmp(a) >= 0 && v[0] === a[0] && v[1] === a[1];
  return cmp(a) >= 0 && v[0] === a[0];
};
for (const t of tools) {
  const r = lock.packages["node_modules/" + t]?.engines?.node;
  if (r && !r.split("||").some(one)) console.log(t + " " + r);
}' "$PWD/mapoker-frontend/package-lock.json" 2>&1) || bad="package-lock を読めない: $bad"
    if [ -n "$bad" ]; then
        miss node "$nv ($(printf '%s' "$bad" | tr '\n' ';' | sed 's/;$//; s/;/; /g') を満たさない。推奨 24: nvm install 24)"
    elif [ "${nv%%.*}" = 24 ]; then ok node "$nv"
    else warn node "$nv (動作可。CI と Dockerfile は 24: nvm install 24)"; fi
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
    case "${PLAYWRIGHT_BROWSERS_PATH-}" in
        0) cache=$pw/.local-browsers ;;
        '') cache=${XDG_CACHE_HOME:-$HOME/.cache}/ms-playwright ;;
        *) cache=$PLAYWRIGHT_BROWSERS_PATH ;;
    esac
    if [ -n "$rev" ] && [ -f "$cache/chromium-$rev/INSTALLATION_COMPLETE" ]; then
        ok chromium "Playwright chromium-$rev"
    else
        warn chromium "chromium-${rev:-?} がない: cd mapoker-frontend && npx playwright install chromium"
    fi
fi

exit "$result"
