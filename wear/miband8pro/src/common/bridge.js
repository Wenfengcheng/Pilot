// Message link to Pilot on the phone (through Mi Fitness). Pilot answers with JSON messages that carry
// `t` (type): `list`, `session` and `result`; see WearProtocol.kt in the Android app.
import interconnect from '@system.interconnect'

let conn = null
let nextRid = 1
const listeners = []

function emit(msg) {
  listeners.slice().forEach((fn) => {
    try {
      fn(msg)
    } catch (e) {
      console.log('listener error ' + e)
    }
  })
}

function connection() {
  if (conn) return conn
  conn = interconnect.instance()
  conn.onmessage = (res) => {
    let msg = res && res.data
    if (typeof msg === 'string') {
      try {
        msg = JSON.parse(msg)
      } catch (e) {
        return
      }
    }
    if (msg && msg.t) emit(msg)
  }
  conn.onopen = () => emit({ t: '_open' })
  conn.onclose = (res) => emit({ t: '_close', code: res && res.code })
  conn.onerror = (res) => emit({ t: '_error', code: res && res.code, msg: res && res.data })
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
    fail: (res, code) => done && done(false, code !== undefined ? code : res && res.code)
  })
}

/** A request id to match Pilot's `result` reply. */
export function rid() {
  nextRid += 1
  return 'r' + Date.now() + '-' + nextRid
}
