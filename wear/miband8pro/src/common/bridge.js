// Message link to Pilot on the phone (through Mi Fitness). Pilot answers with JSON messages that carry
// `t` (type): `list`, `session` and `result`; see WearProtocol.kt in the Android app.
import interconnect from '@system.interconnect'

export const VERSION = '1.0.3'

let conn = null
let nextRid = 1
let rxReports = 0
let dbgSent = 0
const listeners = []

function clip(s, n) {
  s = String(s)
  return s.length > n ? s.slice(0, n) + '…' : s
}

function describe(value) {
  if (typeof value === 'string') return value
  try {
    return JSON.stringify(value)
  } catch (e) {
    return String(value)
  }
}

/**
 * Debug line for the phone: Pilot writes it to its diagnostics log as `[WearRpk]`, so the band's
 * behaviour can be read with adb (the band itself has no reachable console). Capped per launch.
 */
export function report(text) {
  if (dbgSent >= 30) return
  dbgSent += 1
  console.log('dbg ' + text)
  try {
    connection().send({ data: { t: 'dbg', v: 1, m: clip(text, 300) } })
  } catch (e) {
    console.log('dbg send error ' + e)
  }
}

function emit(msg) {
  listeners.slice().forEach((fn) => {
    try {
      fn(msg)
    } catch (e) {
      report('listener error ' + msg.t + ': ' + e)
    }
  })
}

function parse(raw) {
  let msg = raw
  // Pilot wraps messages as {"data": {...}}; depending on the firmware we get that whole string,
  // the parsed object, or only the inner value (a string or an object). Unwrap until we see `t`.
  for (let i = 0; i < 3; i += 1) {
    if (typeof msg === 'string') {
      try {
        msg = JSON.parse(msg)
      } catch (e) {
        return null
      }
    }
    if (msg && msg.t) return msg
    if (msg && msg.data !== undefined) msg = msg.data
    else return null
  }
  return null
}

function connection() {
  if (conn) return conn
  conn = interconnect.instance()
  conn.onmessage = (res) => {
    const raw = res && res.data
    const msg = parse(raw)
    if (rxReports < 3 || !msg) {
      rxReports += 1
      report('rx ' + typeof raw + ' ' + (msg ? 't=' + msg.t : 'UNPARSED') + ' ' + clip(describe(raw), 120))
    }
    if (msg) emit(msg)
  }
  conn.onopen = () => emit({ t: '_open' })
  conn.onclose = (res) => {
    report('close ' + describe(res))
    emit({ t: '_close', code: res && res.code })
  }
  conn.onerror = (res) => {
    report('error ' + describe(res))
    emit({ t: '_error', code: res && res.code, msg: res && res.data })
  }
  return conn
}

export function on(fn) {
  connection()
  listeners.push(fn)
  return () => {
    const i = listeners.indexOf(fn)
    if (i >= 0) listeners.splice(i, 1)
  }
}

/** Sends a message; `done(ok, code)` reports whether it reached the phone. */
export function send(data, done) {
  connection().send({
    data: data,
    success: () => done && done(true),
    fail: (res, code) => {
      const c = code !== undefined ? code : res && res.code
      report('send ' + data.t + ' failed ' + c + ' ' + describe(res))
      if (done) done(false, c)
    }
  })
}

/** A request id to match Pilot's `result` reply. */
export function rid() {
  nextRid += 1
  return 'r' + Date.now() + '-' + nextRid
}
