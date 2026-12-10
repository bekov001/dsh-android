/**
 * dsh-ping: lets an agent ping the user on purpose.
 *
 * The `pings` projection folds successful `notify_user` tool results into
 * `{ count, last }`, which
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
const RESULT_PREFIX = 'Phone notification queued: '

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
const isView = (v) => typeof v === 'object' && v !== null && Number.isInteger(v.count) && v.count >= 0 && isLast(v.last)
const isState = (v) => isView(v) && Array.isArray(v.pending) && v.pending.every((id) => typeof id === 'string')

export const initialState = Object.freeze({ count: 0, last: null, pending: Object.freeze([]) })

/** Keep legacy pings and derive new ones from the harness's durable tool results. */
export function applyPing(state, event) {
  if (event.type === EVENT_TYPE && typeof event.data?.message === 'string') {
    return { ...state, count: state.count + 1, last: { seq: event.seq, time: event.time, message: event.data.message } }
  }
  if (event.type === 'tool/call' && event.data?.name === TOOL_NAME) {
    return { ...state, pending: [...state.pending, event.data.callId] }
  }
  if (event.type === 'turn/end') {
    return state.pending.length ? { ...state, pending: [] } : state
  }
  if (event.type !== 'tool/result') return state
  const result = event.data?.message
  if (!state.pending.includes(result?.toolCallId)) return state
  const pending = state.pending.filter((id) => id !== result.toolCallId)
  const text = result.content?.[0]?.text
  // The old renderer used a different prefix and already logged `ping/sent`.
  if (result.isError || typeof text !== 'string' || !text.startsWith(RESULT_PREFIX)) return { ...state, pending }
  const message = text.slice(RESULT_PREFIX.length)
  return { pending, count: state.count + 1, last: { seq: event.seq, time: event.time, message } }
}

export const pingsProjection = {
  key: 'pings',
  stateSchema: schema(isState),
  stateVersion: 2,
  init: () => initialState,
  apply: applyPing,
  wire: {
    viewSchema: schema(isView),
    view: ({ count, last }) => ({ count, last }),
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
    render: (_args, value) => [{ type: 'text', text: RESULT_PREFIX + value.message }],
  },
  async execute(args, exec) {
    if (!exec.agent) throw new Error('notify_user requires an owning agent session')
    const message = normalizeMessage(args?.message)
    return { sent: true, message }
  },
}

export async function apply(ctx) {
  // Registration resolves once the projection is installed; a failure rejects here.
  await ctx.sessionProjections.register(pingsProjection)
  ctx.tools.register(notifyUserTool)
}
