import assert from 'node:assert/strict'
import test from 'node:test'
import { EVENT_TYPE, MAX_MESSAGE, apply, applyPing, initialState, normalizeMessage, notifyUserTool, pingsProjection } from '../lib/index.js'

test('pings fold counts ping events and keeps the last message', () => {
  const unrelated = { type: 'todo/write', seq: 1, data: {} }
  assert.equal(applyPing(initialState, unrelated), initialState, 'unrelated events keep the same reference')
  const one = applyPing(initialState, { type: EVENT_TYPE, seq: 7, time: 100, data: { message: 'Build is green' } })
  assert.deepEqual(one, { pending: [], count: 1, last: { seq: 7, time: 100, message: 'Build is green' } })
  const two = applyPing(one, { type: EVENT_TYPE, seq: 9, time: 200, data: { message: 'Price dropped' } })
  assert.equal(two.count, 2)
  assert.equal(two.last.message, 'Price dropped')
})

test('the projection schema accepts its own states and rejects others', () => {
  assert.equal(pingsProjection.stateSchema.parse(initialState), initialState)
  assert.deepEqual(pingsProjection.wire.viewSchema.parse(pingsProjection.wire.view(initialState)), { count: 0, last: null })
  const state = { count: 1, last: { seq: 3, time: 1, message: 'x' } }
  assert.deepEqual(pingsProjection.wire.viewSchema.parse(pingsProjection.wire.view(state)), state)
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

test('only a successful, matched tool result emits a new ping', async () => {
  const exec = { agent: { session: { append: () => assert.fail('must use the harness tool result') } } }
  const output = await notifyUserTool.execute({ message: ' Build is green ' }, exec)
  assert.deepEqual(output, { sent: true, message: 'Build is green' })
  await assert.rejects(notifyUserTool.execute({ message: 'x' }, {}), /owning agent/)
  const result = {
    type: 'tool/result', seq: 10, time: 100,
    data: { message: { toolCallId: 'call', content: notifyUserTool.output.render({}, output), isError: false } },
  }
  assert.equal(applyPing(initialState, result), initialState)
  const pending = applyPing(initialState, { type: 'tool/call', data: { name: 'notify_user', callId: 'call' } })
  const failed = { ...result, data: { message: { ...result.data.message, isError: true } } }
  assert.deepEqual(applyPing(pending, failed), initialState)
  const sent = applyPing(pending, result)
  assert.deepEqual(pingsProjection.wire.view(sent), { count: 1, last: { seq: 10, time: 100, message: 'Build is green' } })
  assert.equal(applyPing(sent, result), sent)

  const legacy = applyPing(pending, { type: EVENT_TYPE, seq: 9, time: 99, data: { message: 'Build is green' } })
  const oldResult = { ...result, data: { message: { toolCallId: 'call', content: [{ type: 'text', text: 'Notification sent: Build is green' }] } } }
  assert.deepEqual(applyPing(legacy, oldResult), { ...legacy, pending: [] })
})

test('the plugin registers the projection and tool', async () => {
  const registered = []
  await apply({ sessionProjections: { register: async (d) => { registered.push(d.key) } }, tools: { register: (d) => registered.push(d.name) } })
  assert.deepEqual(registered, ['pings', 'notify_user'])
})

test('a rejected projection registration fails activation before the tool appears', async () => {
  const registered = []
  const failing = { sessionProjections: { register: async () => { throw new Error('duplicate key') } }, tools: { register: (d) => registered.push(d.name) } }
  await assert.rejects(apply(failing), /duplicate key/)
  assert.deepEqual(registered, [])
})
