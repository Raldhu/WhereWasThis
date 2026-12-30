/** Runs the MCP server over stdio. stdout belongs to the protocol, so messages go to stderr. */
import { serveStdio } from '@modelcontextprotocol/server/stdio'
import { Backend } from './backend.ts'
import { createServer } from './server.ts'

const url = process.env.WHEREWASTHIS_URL || 'http://localhost:8000'
if (!/^https?:$/.test(URL.parse(url)?.protocol ?? '')) {
  console.error(`WHEREWASTHIS_URL must be an address like http://localhost:8000, not "${url}".`)
  process.exit(1)
}

const backend = new Backend(url)
serveStdio(() => createServer(backend))
console.error(`WhereWasThis MCP server, using ${backend.url}`)
