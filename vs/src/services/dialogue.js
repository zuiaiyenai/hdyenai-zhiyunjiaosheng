import { request } from './api'

export function listDialogueScenarios() {
  return request('/speaking_practice/dialogue/scenarios')
}

export function startDialogueSession(scenarioId) {
  return request('/speaking_practice/dialogue/start', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ scenarioId })
  })
}

export function continueDialogueSession(sessionId) {
  return request('/speaking_practice/dialogue/continue', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ sessionId })
  })
}
