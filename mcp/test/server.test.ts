/** Starts the real program over stdio, as an assistant would, against a stand-in for the backend. */
import assert from 'node:assert/strict'
import { once } from 'node:events'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { after, before, beforeEach, test } from 'node:test'
import { fileURLToPath } from 'node:url'
import { Client } from '@modelcontextprotocol/client'
import { StdioClientTransport } from '@modelcontextprotocol/client/stdio'
import { Backend } from '../src/backend.ts'
import { clock } from '../src/server.ts'

const program = fileURLToPath(new URL('../src/index.ts', import.meta.url))

const recording = (id: number, title: string, more = {}) => ({
  id, title, duration_ms: 3_675_000, status: 'ready', error: null, created_at: '2026-12-30T10:00:00+00:00', progress: null, ...more,
})
const hit = (media_id: number, match_ms: number, more = {}) => ({
  chunk_id: match_ms, media_id, title: 'Team meeting', start_ms: 730_000, end_ms: 775_000, text: 'Before. The budget is final. After.',
  score: 0.91234, retrieval_score: 0.03, match_ms, snippet: 'The budget is final.', ...more,
})

let answers: Record<string, unknown> // path (plus ' words' for a word search) → JSON; a number is sent as that HTTP status
let asked: URL[]
let web: Server
let url: string
let client: Client

const connect = async (address: string) => {
  const c = new Client({ name: 'test', version: '1.0.0' })
  await c.connect(
    new StdioClientTransport({ command: process.execPath, args: [program], env: { WHEREWASTHIS_URL: address }, stderr: 'ignore' }),
  )
  return c
}
const call = async (name: string, args: Record<string, unknown> = {}, on = client) => {
  const result = await on.callTool({ name, arguments: args })
  const first = result.content[0]
  return { text: first?.type === 'text' ? first.text : '', data: result.structuredContent as any, isError: result.isError === true }
}

before(async () => {
  web = createServer((req, res) => {
    const target = new URL(req.url!, 'http://backend')
    asked.push(target)
    const words = target.searchParams.get('mode') === 'keyword' ? ' words' : ''
    const answer = answers[target.pathname + words] ?? 404
    res.writeHead(typeof answer === 'number' ? answer : 200, { 'content-type': 'application/json' })
    res.end(typeof answer === 'string' ? answer : JSON.stringify(answer))
  }).listen(0, '127.0.0.1')
  await once(web, 'listening')
  url = `http://127.0.0.1:${(web.address() as AddressInfo).port}`
  client = await connect(`${url}/`)
})
after(async () => {
  await client.close()
  web.close()
})
beforeEach(() => {
  asked = []
  answers = {}
})

test('offers three tools, all read-only', async () => {
  const { tools } = await client.listTools()
  assert.deepEqual(tools.map((t) => t.name).sort(), ['get_transcript', 'list_recordings', 'search_recordings'])
  assert.ok(tools.every((t) => t.annotations?.readOnlyHint))
})

test('a match comes with its title, timestamp, quote and play link', async () => {
  answers['/search'] = [hit(3, 754_900)]
  answers['/media/3/transcript'] = [
    { start_ms: 700_000, end_ms: 730_000, text: 'Long before.' },
    { start_ms: 730_000, end_ms: 755_900, text: 'Before.' },
    { start_ms: 755_900, end_ms: 775_000, text: 'The budget is final.' },
    { start_ms: 775_000, end_ms: 790_000, text: 'Long after.' },
  ]
  const { text, data } = await call('search_recordings', { query: 'budget & costs', recording_id: 3, limit: 2 })
  assert.equal(asked[0]?.search, '?q=budget+%26+costs&k=2&media_id=3')
  assert.deepEqual(data.matches, [
    {
      recording_id: 3, title: 'Team meeting', timestamp: '12:34', start_seconds: 754, quote: 'The budget is final.',
      passage: '[12:10] Before.\n[12:35] The budget is final.', relevance: 0.91, play_url: `${url}/media/3/file#t=754`,
    },
  ])
  assert.match(text, /Team meeting \(recording 3\) at 12:34/)
})

test('a sentence found through two overlapping passages is listed once', async () => {
  answers['/search'] = [hit(3, 754_000), hit(3, 754_900), hit(3, 900_000), hit(4, 754_000)]
  const { data } = await call('search_recordings', { query: 'budget' })
  assert.deepEqual(data.matches.map((m: any) => [m.recording_id, m.start_seconds]), [[3, 754], [3, 900], [4, 754]])
})

test('falls back to a word search, and says that it is less certain', async () => {
  answers['/search'] = []
  answers['/search words'] = [hit(3, 754_000, { score: 0.1 })]
  const { text, data } = await call('search_recordings', { query: 'budget', recording_id: 3 })
  assert.equal(asked[1]?.search, '?q=budget&k=5&mode=keyword&rerank=false&media_id=3')
  assert.equal(data.matches.length, 1)
  assert.equal(data.matches[0].relevance, undefined)
  assert.match(data.note, /No confident match/)
  assert.match(text, /^No confident match[^]*at 12:34\n/)

  asked = []
  answers['/search'] = [hit(3, 754_000)]
  assert.equal((await call('search_recordings', { query: 'budget' })).data.note, undefined)
  assert.ok(asked.every((u) => u.searchParams.get('mode') !== 'keyword'))
})

test('no match says whether it was not said or cannot be searched yet', async () => {
  answers['/search'] = []
  answers['/media'] = []
  assert.match((await call('search_recordings', { query: 'x' })).text, /no recordings yet/)

  answers['/media'] = [recording(1, 'A'), recording(2, 'B', { status: 'queued' })]
  assert.match((await call('search_recordings', { query: 'x' })).text, /1 searchable recording\. 1 more can't/)

  answers['/media/2'] = recording(2, 'B', { status: 'transcribing', progress: 0.4 })
  assert.match((await call('search_recordings', { query: 'x', recording_id: 2 })).text, /can't be searched yet: transcribing, 40% done/)

  const unknown = await call('search_recordings', { query: 'x', recording_id: 9 })
  assert.ok(unknown.isError)
  assert.match(unknown.text, /no recording 9/)
})

test('lists recordings and filters them by title', async () => {
  answers['/media'] = [
    recording(2, 'Physics lecture', { status: 'failed', error: 'no audio', duration_ms: null }),
    recording(1, 'Team meeting'),
  ]
  const all = await call('list_recordings')
  assert.equal(all.data.total, 2)
  assert.match(all.text, /2\. Physics lecture \(length not known yet, added 2026-12-30\): failed \(no audio\)/)
  const some = await call('list_recordings', { title: 'MEET' })
  assert.deepEqual(some.data.recordings.map((r: any) => [r.recording_id, r.duration]), [[1, '1:01:15']])
})

test('a transcript can be cut to a part', async () => {
  answers['/media/1'] = recording(1, 'Team meeting')
  answers['/media/1/transcript'] = [0, 10, 20, 30].map((s) => ({ start_ms: s * 1000, end_ms: s * 1000 + 10_000, text: `Said at ${s}.` }))
  const { data } = await call('get_transcript', { recording_id: 1, start_seconds: 12, end_seconds: 30 })
  assert.equal(data.transcript, '[0:10] Said at 10.\n[0:20] Said at 20.')
})

test('a long transcript comes in parts, with nothing lost or repeated', async () => {
  const said = Array.from({ length: 500 }, (_, i) => ({ start_ms: i * 7_013, end_ms: (i + 1) * 7_013, text: `Line ${i} ${'word '.repeat(15)}`.trim() }))
  answers['/media/1'] = recording(1, 'Long')
  answers['/media/1/transcript'] = said
  const lines: string[] = []
  let start: number | undefined = 0
  let parts = 0
  while (start !== undefined && parts < 20) {
    const { data } = await call('get_transcript', { recording_id: 1, start_seconds: start })
    lines.push(...data.transcript.split('\n'))
    start = data.next_start_seconds
    parts++
  }
  assert.ok(parts > 1)
  assert.deepEqual(lines.map((l) => l.replace(/^\[.*?\] /, '')), said.map((s) => s.text))
})

test('bad input and unfinished recordings are explained', async () => {
  assert.ok((await call('search_recordings', { query: '  ' })).isError)
  assert.ok((await call('search_recordings', { query: 'x', limit: 50 })).isError)
  assert.match((await call('get_transcript', { recording_id: 1, start_seconds: 9, end_seconds: 3 })).text, /must be after/)
  answers['/media/1'] = recording(1, 'New one', { status: 'queued' })
  assert.match((await call('get_transcript', { recording_id: 1 })).text, /"New one" has no transcript yet: queued/)
})

test('backend trouble is explained, and the server keeps running', async () => {
  answers['/media'] = 500
  assert.match((await call('list_recordings')).text, /error 500/)
  answers['/media'] = { hello: 'world' }
  assert.match((await call('list_recordings')).text, /doesn't answer like WhereWasThis/)
  answers['/media'] = '<html>'
  assert.match((await call('list_recordings')).text, /doesn't answer like WhereWasThis/)
  answers['/media'] = []
  assert.equal((await call('list_recordings')).isError, false)
})

test('says how to start a backend that is not running', async () => {
  const lonely = await connect('http://127.0.0.1:1')
  const { text, isError } = await call('list_recordings', {}, lonely)
  await lonely.close()
  assert.ok(isError)
  assert.match(text, /Start it with backend\/start\.sh/)
})

test('gives up on a backend that never answers', async () => {
  const silent = createServer(() => {}).listen(0, '127.0.0.1')
  await once(silent, 'listening')
  const backend = new Backend(`http://127.0.0.1:${(silent.address() as AddressInfo).port}`, 100)
  await assert.rejects(backend.recordings(), /took longer than 0\.1 s/)
  silent.closeAllConnections()
  silent.close()
})

test('timestamps', () => {
  assert.deepEqual([0, 75.9, 3675].map(clock), ['0:00', '1:15', '1:01:15'])
})
