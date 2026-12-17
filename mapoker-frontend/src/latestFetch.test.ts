import { describe, expect, it } from 'vitest'
import { createLatestFetch } from './latestFetch'

function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => { resolve = r })
  return { promise, resolve }
}

describe('createLatestFetch', () => {
  it('取得中に更新がなければ、結果を返す', async () => {
    const latest = createLatestFetch()
    expect(await latest.run(async () => 'state')).toBe('state')
  })

  it('取得中にプッシュ更新が届いたら、取り直した結果を返す', async () => {
    const latest = createLatestFetch()
    const results = ['stale', 'fresh']
    let calls = 0
    const value = await latest.run(async () => {
      if (calls === 0) latest.pushed()
      return results[calls++]
    })
    expect(value).toBe('fresh')
    expect(calls).toBe(2)
  })

  it('後から始めた取得があれば、古い取得の結果は捨てる', async () => {
    const latest = createLatestFetch()
    const slow = deferred<string>()
    const older = latest.run(() => slow.promise)
    const newer = latest.run(async () => 'new')
    expect(await newer).toBe('new')
    slow.resolve('old')
    expect(await older).toBeNull()
  })

  it('更新が続く場合は、上限まで試して捨てる', async () => {
    const latest = createLatestFetch()
    let calls = 0
    const value = await latest.run(async () => {
      calls++
      latest.pushed()
      return 'stale'
    })
    expect(value).toBeNull()
    expect(calls).toBe(3)
  })
})
