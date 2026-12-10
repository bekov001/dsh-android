# dsh-ping

A small DSH host plugin that lets an agent ping your phone on purpose.

- Tool `notify_user({ message })`: the agent calls it when something needs your attention, for example a condition it was polling for came true.
- Session projection `pings` (`{ count, last: { seq, time, message } }`): clients see each ping through snapshots and the `session/control` change feed. A ping is counted from the tool's successful result in the session log, so it survives restarts and replays. The Android app turns a rising `count` into a high-priority notification.

Together with DSH Schedule (`schedule_create` with `every_seconds`, `cron` and others), an agent can check something on a timer, stay quiet while nothing changes, and ping you when it does. Turn on **Agent mode** for that chat in the app so ordinary replies stop notifying you.

## Install

1. Copy this folder somewhere stable, for example `~/.dsh/integrations/dsh-ping`.
2. In `~/.dsh/profiles/web/package.json` add `"dsh-ping": "link:<that folder>"` to `dependencies` and `"dsh-ping"` to `dsh.profile.bundles`, then run `pnpm install` in that profile folder.
3. Timers: on DSH 0.2.2 and later, `dsh web` mounts Schedule itself and the shipped presets carry the `schedule_*` tools, so add nothing (a custom preset needs a `tool-schedule` row, `@deepseek-ai/dsh-tool-schedule`). On 0.2.0, Schedule ships switched off: enable the bundle `@deepseek-ai/dsh-experimental-schedule-bundle`, or insert the `schedule` and `ui-schedule` rows yourself in `cordis.patch.yml` if your profile already has a `time-context` row.
4. Restart `dsh web`.

The plugin imports nothing from DSH: a linked plugin cannot resolve `@deepseek-ai/*` packages from a dynamic import, so the tool is registered as a plain definition.

```bash
node --test host/dsh-ping/test/*.test.mjs
```
