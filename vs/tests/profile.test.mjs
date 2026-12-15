import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'

test('successful authentication opens the personal center', async () => {
  const source = await readFile(new URL('../src/App.vue', import.meta.url), 'utf8')

  assert.match(source, /loginOpen\.value = false[\s\S]*page\.value = 'profile'/)
  assert.match(source, /page === 'profile'/)
  assert.match(source, /connection\.username/)
  assert.match(source, /connection\.userId/)
  assert.match(source, /@click="logout"/)
})

test('the signed-in header opens the personal center instead of logging out', async () => {
  const source = await readFile(new URL('../src/components/AppHeader.vue', import.meta.url), 'utf8')

  assert.match(source, /emit\('navigate', 'profile'\)/)
  assert.match(source, /打开个人中心/)
  assert.doesNotMatch(source, /点击退出登录/)
})
