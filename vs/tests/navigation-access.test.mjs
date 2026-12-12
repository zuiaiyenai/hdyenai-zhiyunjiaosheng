import assert from 'node:assert/strict'
import { test } from 'node:test'
import { canAccessPage, navigationForRole } from '../src/navigation.js'

test('ordinary users cannot see or open the task center', () => {
  assert.equal(navigationForRole('USER').some(([page]) => page === 'tasks'), false)
  assert.equal(canAccessPage('tasks', 'USER'), false)
  assert.equal(canAccessPage('tasks', null), false)
})

test('administrators keep the task center while ordinary pages remain available', () => {
  assert.equal(navigationForRole('ADMIN').some(([page]) => page === 'tasks'), true)
  assert.equal(canAccessPage('tasks', 'ADMIN'), true)
  assert.equal(canAccessPage('home', 'USER'), true)
})

test('personal center is available only after login', () => {
  assert.equal(navigationForRole('USER').some(([page]) => page === 'profile'), true)
  assert.equal(navigationForRole(null).some(([page]) => page === 'profile'), false)
  assert.equal(canAccessPage('profile', 'USER'), true)
  assert.equal(canAccessPage('profile', null), false)
})
