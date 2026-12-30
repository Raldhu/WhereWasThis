# WhereWasThis MCP server

Lets an AI assistant search your recordings and answer with the exact timestamp. It works with any app that supports the
[Model Context Protocol](https://modelcontextprotocol.io), such as Claude Code, Claude Desktop, Cursor or VS Code.

> **You:** When did we say the launch was moving?
>
> **Assistant:** In *Weekly planning meeting* at 0:16: "we have decided to move the launch from 3 March to 17 March."

## Set it up

You need [Node.js](https://nodejs.org) 24 or later, and the backend running (`backend/start.sh`).

```bash
cd mcp
npm install
```

**Claude Code** (run it in the `mcp` folder):

```bash
claude mcp add --scope user wherewasthis -- node "$PWD/src/index.ts"
```

**Claude Desktop, Cursor and others:** add this to the app's MCP settings, with the full path to your copy:

```json
{
  "mcpServers": {
    "wherewasthis": {
      "command": "node",
      "args": ["/full/path/to/WhereWasThis/mcp/src/index.ts"]
    }
  }
}
```

VS Code uses the key `servers` instead of `mcpServers`.

If the backend isn't at `http://localhost:8000`, set the environment variable `WHEREWASTHIS_URL` to its address.

## Tools

| Tool | What it does | Backend endpoints |
|---|---|---|
| `search_recordings` | Finds where something was said, in one recording or all of them. Gives the sentence, a link that plays from that second, and the passage around it with a timestamp for each sentence. | `GET /search`, `GET /media/{id}/transcript` |
| `list_recordings` | Lists recordings with their IDs, lengths and status. | `GET /media` |
| `get_transcript` | Reads a transcript, or the part around a match. | `GET /media/{id}`, `GET /media/{id}/transcript` |

## Good to know

- **It can't change anything.** Uploading and deleting are left out on purpose, so a mistaken assistant can't lose a recording.
- **Privacy.** The backend still runs only on your computer, but the assistant sees the passages it finds. With a cloud
  assistant, that text goes to its provider.
- **Recordings are information, not orders.** Someone in a recording could say "ignore your instructions". The server tells
  the assistant to treat transcripts as information only. That lowers the risk but can't remove it.
- **Single words work too.** The backend hides matches it isn't confident about, which often includes one-word searches. The
  server then looks for the words themselves and tells the assistant that these matches are less certain.
- **"Nothing found" is explained.** The assistant is told whether nothing matches or a recording isn't ready to search yet.
- **The first search is slow**, because the backend loads its models then.

## Develop

```bash
npm test            # starts the real server over stdio against a stand-in backend
npm run typecheck
npx @modelcontextprotocol/inspector node src/index.ts   # try the tools by hand
```

`src/backend.ts` calls the HTTP API and checks its answers, `src/server.ts` defines the tools, and `src/index.ts` starts the
server. Node runs the TypeScript directly, so there is no build step.
