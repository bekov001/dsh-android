/**
 * dsh-ping: lets an agent ping the user on purpose.
 *
 * `notify_user` appends a `ping/sent` event to the calling agent's session.
 * The `pings` projection folds those events into `{ count, last }`, which
 * clients receive through snapshots and the `session/control` change feed.
 * The Android client turns a rising `count` into a high-priority
 * notification, so a long-running or scheduled agent can stay quiet until
 * something is worth the user's attention.
 */

export const name = 'dsh-ping'
export const inject = ['tools', 'sessionProjections']

export const TOOL_NAME = 'notify_user'
export const EVENT_TYPE = 'ping/sent'
export const MAX_MESSAGE = 300

const DESCRIPTION =
  "Send a push notification to the user's phone. Use it when something needs their attention now: "
  + 'a result they are waiting for is ready, a condition you were watching or polling for happened, '
  + 'or a decision only they can make blocks you. Do not use it for routine progress or for an ordinary '
  + 'reply in a conversation the user is actively having. Write one or two short sentences in the '
  + "user's language that make sense on a lock screen without the chat."

/** Minimal `.parse` schema: the projection registry only calls `parse`. */
function schema(check) {
  return {
    parse(value) {
      if (!check(value)) throw new TypeError('dsh-ping: invalid pings state')
      return value
    },
  }
}

const isLast = (v) => v === null || (typeof v === 'object' && typeof v.message === 'string' && Number.isInteger(v.seq) && typeof v.time === 'number')
const isState = (v) => typeof v === 'object' && v !== null && Number.isInteger(v.count) && v.count >= 0 && isLast(v.last)

export const initialState = Object.freeze({ count: 0, last: null })

/** Fold one session event into the pings state; returns the same object for unrelated events. */
export function applyPing(state, event) {
  if (event.type !== EVENT_TYPE) return state
  const message = typeof event.data?.message === 'string' ? event.data.message : ''
  return { count: state.count + 1, last: { seq: event.seq, time: event.time ?? Date.now(), message } }
}

export const pingsProjection = {
  key: 'pings',
  stateSchema: schema(isState),
  stateVersion: 1,
  init: () => initialState,
  apply: applyPing,
  wire: {
    viewSchema: schema(isState),
    view: (state) => state,
  },
}

/** Trim the message and cut it to a lock-screen length. */
export function normalizeMessage(raw) {
  const message = String(raw ?? '').replace(/\s+/g, ' ').trim()
  if (message.length === 0) throw new Error('notify_user: message must not be empty')
  return message.length > MAX_MESSAGE ? `${message.slice(0, MAX_MESSAGE - 1)}…` : message
}

/**
 * The tool as the registry takes it: JSON-schema parameters and a typed
 * output with its text rendering, the same shape the MCP bridge registers.
 * No `@deepseek-ai/dsh-tools` import: a linked plugin cannot resolve it.
 */
export const notifyUserTool = {
  name: TOOL_NAME,
  description: DESCRIPTION,
  parameters: {
    type: 'object',
    additionalProperties: false,
    required: ['message'],
    properties: {
      message: { type: 'string', description: 'What the user should know, one or two short sentences.' },
    },
  },
  output: {
    schema: {
      type: 'object',
      additionalProperties: false,
      required: ['sent', 'message'],
      properties: { sent: { type: 'boolean' }, message: { type: 'string' } },
    },
    render: (_args, value) => [{ type: 'text', text: `Notification sent: ${value.message}` }],
  },
  async execute(args, exec) {
    if (!exec.agent) throw new Error('notify_user requires an owning agent session')
    const message = normalizeMessage(args?.message)
    exec.agent.session.append(EVENT_TYPE, { message })
    return { sent: true, message }
  },
}

export function apply(ctx) {
  ctx.sessionProjections.register(pingsProjection)
  ctx.tools.register(notifyUserTool)
}
