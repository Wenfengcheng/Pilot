// Fails the build when bridge.js's VERSION (reported to Pilot in `hello`) drifts from manifest.json.
const fs = require('fs')
const path = require('path')
const src = path.join(__dirname, '..', 'src')
const manifest = JSON.parse(fs.readFileSync(path.join(src, 'manifest.json'), 'utf8'))
const bridge = fs.readFileSync(path.join(src, 'common', 'bridge.js'), 'utf8')
const m = bridge.match(/VERSION = '([^']+)'/)
if (!m || m[1] !== manifest.versionName) {
  console.error(`bridge.js VERSION ${m && m[1]} != manifest.json versionName ${manifest.versionName}`)
  process.exit(1)
}
// Only the RPK being built is left in dist, so Pilot bundles exactly that one.
fs.rmSync(path.join(__dirname, '..', 'dist'), { recursive: true, force: true })