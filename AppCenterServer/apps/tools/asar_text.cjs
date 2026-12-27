// Repack in a private build directory with @electron/asar 4.2.0.
const { createRequire } = require('node:module')
const { dirname, relative, resolve } = require('node:path')
const asar = createRequire(resolve('app.asar'))('@electron/asar')
const { readFileSync } = require('node:fs')
const { Readable } = require('node:stream')

const [archive, patch] = process.argv.slice(2)
const rule = JSON.parse(readFileSync(0, 'utf8'))
const pattern = new RegExp(rule.pattern, 'g')
const entries = new Map(asar.listPackage(archive).map(name => {
  const path = name.slice(1)
  return [path, asar.statFile(archive, path, false)]
}))
const read = path => asar.extractFile(archive, path)

const utf8 = new TextDecoder('utf-8', { fatal: true, ignoreBOM: true })
const matches = []
for (const [path, item] of entries) {
  if (!('offset' in item) || !/\.[cm]?js$/.test(path)) continue
  const text = utf8.decode(read(path))
  for (const match of text.matchAll(pattern)) matches.push({ path, text: match.input })
}
if (matches.length !== 1) {
  throw new Error(patch + ' 匹配到 ' + matches.length + ' 处，无法唯一定位。请复核新版应用的补丁规则。')
}

const [{ path: target, text }] = matches
const edits = new Map([[target, Buffer.from(text.replace(pattern, rule.replacement))]])

// Only the edited module needs to be compiled from source on its next load.
const index = '.owl-cjs-cache.json'
entries.delete(target + '.owl-cjs-cache')
if (entries.has(index)) {
  const cache = JSON.parse(read(index))
  if (Object.hasOwn(cache, target)) {
    delete cache[target]
    edits.set(index, Buffer.from(JSON.stringify(cache)))
  }
}

const streams = []
for (const [path, item] of entries) {
  const entry = { path, unpacked: !!item.unpacked }
  if (item.files) streams.push({ ...entry, type: 'directory' })
  else if (item.link) streams.push({ ...entry, type: 'link', symlink: relative(dirname(path), item.link) })
  else {
    const bytes = edits.get(path) ?? read(path)
    streams.push({ ...entry, type: 'file', stat: { size: bytes.length, mode: item.executable ? 0o755 : 0o644 },
      streamGenerator: () => Readable.from(bytes) })
  }
}
asar.createPackageFromStreams('app.asar', streams).then(() => console.log(patch + ' → ' + target))
