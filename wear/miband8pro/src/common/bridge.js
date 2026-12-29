// Message link to Pilot on the phone (through Mi Fitness). Pilot answers with JSON messages that carry
// `t` (type): `list`, `session` and `result`; see WearProtocol.kt in the Android app.
import interconnect from '@system.interconnect'

export const VERSION = '1.0.10'

// Identifies this copy of the module (pages are bundled separately), for the hello diagnostics.
const MODULE_ID = Math.floor(Math.random() * 1000)

// Every page is bundled separately with its own copy of this module, so the connection and counters live on the
// global object: one interconnect instance for the whole app instead of one per page overwriting the others.
const G = typeof globalThis !== 'undefined' ? globalThis : typeof global !== 'undefined' ? global : {}
const S = G.__pilotBridge || (G.__pilotBridge = { conn: null, rid: 1, rx: 0, dbg: 0, status: '', up: false, held: [], total: 0 })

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

/** Short state of the link for the screen (shown while not connected) and the phone's log. */
function setStatus(text) {
  S.status = text
  emit({ t: '_status', m: text })
}

export function status() {
  return S.status
}

/** How many messages from the phone arrived and parsed (shown on screen while not connected). */
export function received() {
  return S.total || 0
}

// The page that last attached gets every message. One handler instead of a listener list: the band calls a page's
// onHide while it is still on screen, and removing its listener there left nobody to take the list (1.0.9 logs: L0).
let handler = null

function emit(msg) {
  if (!handler) return
  try {
    handler(msg)
  } catch (e) {
    report('handler error ' + msg.t + ': ' + e)
  }
}
function rawSend(data, done) {
  try {
    connection().send({
      data: data,
      success: () => done && done(true),
      fail: (res, code) => done && done(false, code !== undefined ? code : res && res.code, res)
    })
  } catch (e) {
    if (done) done(false, 'exception', String(e))
  }
}

/**
 * Debug line for the phone: Pilot writes it to its diagnostics log as `[WearRpk]`, so the band's behaviour can be
 * read with adb (the band itself has no reachable console). Capped per launch.
 */
export function report(text) {
  console.log('dbg ' + text)
  if (S.dbg >= 30) return
  S.dbg += 1
  const data = { t: 'dbg', v: 1, m: clip(text, 300) }
  // Before the link is up (no message from the phone yet) a send is dropped: hold the line until it is.
  if (S.up) rawSend(data)
  else if (S.held.length < 10) S.held.push(data)
}

function linkUp() {
  if (S.up) return
  S.up = true
  const held = S.held
  S.held = []
  held.forEach((data) => rawSend(data))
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

// interconnect.instance() is one object for the whole app with a single onmessage/onopen/... slot. Pages are bundled
// separately, so a page that installs its handlers can cut the previous page off (BandPilot hit exactly this: back on
// the first page nothing arrived any more). bind() is run on every on() (each page's onShow) to take the slot back.
function bind(conn) {
  conn.onmessage = (res) => {
    const raw = res && res.data
    const msg = parse(raw)
    linkUp()
    if (S.rx < 3 || !msg) {
      S.rx += 1
      report('rx ' + typeof raw + ' ' + (msg ? 't=' + msg.t : 'UNPARSED') + ' ' + clip(describe(raw), 120))
    }
    if (msg) {
      S.total = (S.total || 0) + 1
      emit(msg)
    }
  }
  conn.onopen = (res) => {
    setStatus('通道已打开')
    emit({ t: '_open', re: !!(res && res.isReconnected) })
  }
  conn.onclose = (res) => {
    S.up = false
    setStatus('通道关闭 ' + clip(describe(res), 40))
    emit({ t: '_close', code: res && res.code })
  }
  conn.onerror = (res) => {
    setStatus('通道错误 ' + clip(describe(res), 40))
    emit({ t: '_error', code: res && res.code, msg: res && res.data })
  }
}

function connection() {
  if (S.conn) return S.conn
  S.conn = interconnect.instance()
  bind(S.conn)
  return S.conn
}

/** Takes the connection's single handler slot for this copy of the module (see bind). */
export function rebind() {
  try {
    bind(connection())
  } catch (e) {
    setStatus('创建通道失败 ' + clip(String(e), 60))
  }
}

/** Short state for the phone's log: module id, handler set, messages received, link up. */
export function info() {
  return 'm' + MODULE_ID + (handler ? ' h' : ' noh') + ' r' + (S.total || 0) + (S.up ? ' up' : '')
}

/** Makes `fn` receive every message from now on (and takes the connection's handler slot for this module). */
export function attach(fn) {
  handler = fn
  rebind()
}
/** Sends a message; `done(ok, code)` reports whether it reached the phone. */
export function send(data, done) {
  rawSend(data, (ok, code, res) => {
    if (!ok) {
      setStatus('发送 ' + data.t + ' 失败 ' + code + (res ? ' ' + clip(describe(res), 40) : ''))
      if (data.t !== 'dbg') report('send ' + data.t + ' failed ' + code + ' ' + describe(res))
    }
    if (done) done(ok, code)
  })
}

/**
 * Checks the link before talking: getReadyState (1 = connected, 2 = failed) and, when not connected, the
 * diagnosis code; both shown on screen. `done(connected)`.
 */
export function check(done) {
  let conn
  try {
    conn = connection()
  } catch (e) {
    setStatus('创建通道失败 ' + clip(String(e), 60))
    done(false)
    return
  }
  // The Band 8 Pro firmware has no getReadyState/diagnosis ("not a function"): just try sending.
  if (typeof conn.getReadyState !== 'function') {
    setStatus('等待手环与手机的通道打开…')
    done(true)
    return
  }
  let finished = false
  const finish = (ok) => {
    if (finished) return
    finished = true
    done(ok)
  }
  try {
    conn.getReadyState({
      success: (res) => {
        const st = res && res.status
        setStatus('通道状态 ' + st)
        if (st === 1 || typeof conn.diagnosis !== 'function') {
          finish(st === 1)
          return
        }
        conn.diagnosis({
          timeout: 3000,
          success: (d) => {
            setStatus('通道状态 ' + st + ' 诊断 ' + (d && d.status))
            finish(false)
          },
          fail: (r, c) => {
            setStatus('通道状态 ' + st + ' 诊断失败 ' + c)
            finish(false)
          }
        })
      },
      fail: (res, code) => {
        setStatus('读取通道状态失败 ' + code)
        finish(false)
      }
    })
  } catch (e) {
    setStatus('读取通道状态异常 ' + clip(String(e), 60))
    finish(false)
  }
  setTimeout(() => finish(false), 4000)
}
/** A request id to match Pilot's `result` reply. */
export function rid() {
  S.rid += 1
  return 'r' + Date.now() + '-' + S.rid
}