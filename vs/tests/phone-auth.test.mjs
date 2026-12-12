import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'

test('login modal exposes mock phone-code login and keeps confirmed password registration', async () => {
  const source = await readFile(new URL('../src/components/LoginModal.vue', import.meta.url), 'utf8')

  assert.match(source, /\/auth\/phone\/code/)
  assert.match(source, /\/auth\/phone\/login/)
  assert.match(source, /新手机号验证成功后会自动创建账号/)
  assert.match(source, /mode\.value === 'login' \? login\(\) : register\(\)/)
  assert.match(source, /v-model="confirmPassword"/)
  assert.match(source, /password\.value !== confirmPassword\.value/)
  assert.match(source, /两次输入的密码不一致/)
  assert.match(source, /username\.value = ''[\s\S]*password\.value = ''[\s\S]*confirmPassword\.value = ''/)
  assert.match(source, /@click="switchMode\('register'\)"/)
  assert.match(source, /await request\('\/auth\/register'[\s\S]*await authenticateWithPassword\(username\.value, password\.value\)[\s\S]*emit\('success', 'register'\)/)
  assert.doesNotMatch(source, /安全会话/)
})
