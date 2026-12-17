const MAX_ATTEMPTS = 3

/**
 * 取得結果が、より新しい更新を上書きしないようにする。
 * 取得中にプッシュ更新が届いたら取り直し、後から始めた取得があれば結果を捨てる（null）。
 * 状態の中身は比べない。
 */
export function createLatestFetch() {
  let requests = 0
  let pushes = 0
  return {
    pushed() {
      pushes++
    },
    async run<T>(fetch: () => Promise<T>): Promise<T | null> {
      const request = ++requests
      for (let attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
        const seen = pushes
        const value = await fetch()
        if (request !== requests) return null
        if (seen === pushes) return value
      }
      return null
    },
  }
}
