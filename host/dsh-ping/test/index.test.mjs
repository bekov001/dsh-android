import assert from 'node:assert/strict'
import test from 'node:test'
import { EVENT_TYPE, MAX_MESSAGE, apply, applyPing, initialState, normalizeMessage, notifyUserTool, pingsProjection } from '../lib/index.js'

test('pings fold counts ping events and keeps the last message', () => {
  const unrelated = { type: 'todo/write', seq: 1, data: {} }
  assert.equal(applyPing(initialState, unrelated), initialState, 'unrelated events keep the same reference')
  const one = applyPing(initialState, { type: EVENT_TYPE, seq: 7, time: 100, data: { message: 'Build is green' } })
  assert.deepEqual(one, { count: 1, last: { seq: 7, time: 100, message: 'Build is green' } })
  const two = applyPing(one, { type: EVENT_TYPE, seq: 9, time: 200, data: { message: 'Price dropped' } })
  assert.equal(two.count, 2)
  assert.equal(two.last.message, 'Price dropped')
})

test('the projection schema accepts its own states and rejects others', () => {
  assert.equal(pingsProjection.stateSchema.parse(initialState), initialState)
  const state = { count: 1, last: { seq: 3, time: 1, message: 'x' } }
  assert.equal(pingsProjection.wire.viewSchema.parse(pingsProjection.wire.view(state)), state)
  assert.throws(() => pingsProjection.stateSchema.parse({ count: -1, last: null }))
  assert.throws(() => pingsProjection.stateSchema.parse({ count: 1, last: { seq: 'x' } }))
})

test('messages are trimmed, collapsed and cut to lock-screen length', () => {
  assert.equal(normalizeMessage('  hello\n\n world '), 'hello world')
  assert.throws(() => normalizeMessage('   '), /must not be empty/)
  const long = normalizeMessage('a'.repeat(MAX_MESSAGE + 50))
  assert.equal(long.length, MAX_MESSAGE)
  assert.ok(long.endsWith('…'))
})

test('notify_user appends a ping event to the caller session and the plugin registers both parts', async () => {
  const appended = []
  const exec = { agent: { session: { append: (type, data) => appended.push({ type, data }) } } }
  assert.deepEqual(await notifyUserTool.execute({ message: ' Build is green ' }, exec), { sent: true, message: 'Build is green' })
  assert.deepEqual(appended, [{ type: EVENT_TYPE, data: { message: 'Build is green' } }])
  await assert.rejects(notifyUserTool.execute({ message: 'x' }, {}), /owning agent/)
  assert.deepEqual(notifyUserTool.output.render({}, { sent: true, message: 'm' }), [{ type: 'text', text: 'Notification sent: m' }])

  const registered = []
  apply({ sessionProjections: { register: (d) => registered.push(d.key) }, tools: { register: (d) => registered.push(d.name) } })
  assert.deepEqual(registered, ['pings', 'notify_user'])
})
