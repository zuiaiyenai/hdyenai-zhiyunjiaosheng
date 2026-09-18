import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'

test('login modal exposes mock phone-code login and keeps password registration', async () => {
  const source = await readFile(new URL('../src/components/LoginModal.vue', import.meta.url), 'utf8')

  assert.match(source, /\/auth\/phone\/code/)
  assert.match(source, /\/auth\/phone\/login/)
  assert.match(source, /新手机号验证成功后会自动创建账号/)
  assert.match(source, /mode\.value === 'login' \? login\(\) : register\(\)/)
})
