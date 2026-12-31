import { connect } from 'node:net'
import { join } from 'node:path'
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js'
import { StdioServerTransport } from '@modelcontextprotocol/sdk/server/stdio.js'
import { z } from 'zod'

const server = new McpServer({ name: 'minecraft', version: '0.1.0' })

server.registerTool('status', {
  description: 'Position, health and food (both out of 20), dimension, who is in control, and the current action.',
  annotations: { readOnlyHint: true },
}, ({ signal }) => askGame('status', {}, signal))

server.registerTool('go_to', {
  description: 'Walk to a block (y is the height of the feet). Returns when you arrive, get hurt, find no route, '
    + 'or the user takes over. After 50 seconds it returns "still walking" while you keep going: '
    + 'call it again with the same arguments to keep waiting, or call stop.',
  inputSchema: {
    x: z.int(),
    y: z.int(),
    z: z.int(),
    allow_digging: z.boolean().default(false).describe(
      'Break and place blocks on the way. Can damage builds, so only use it when the user is fine with that.'),
  },
}, (args, { signal }) => askGame('go_to', args, signal))

server.registerTool('stop', {
  description: 'Stop walking.',
}, ({ signal }) => askGame('stop', {}, signal))

/** One connection per call: closing it is how the game learns that the call was cancelled. */
function askGame(tool: string, args: object, signal: AbortSignal) {
  const { promise, resolve } = Promise.withResolvers<string>()
  const socket = connect(join(process.env.XDG_RUNTIME_DIR ?? '', 'minecraft-mcp.sock'))
  const unreachable = JSON.stringify({
    error: 'Minecraft is not reachable. Ask the user to start it with the Minecraft MCP mod installed.',
  })
  let reply = ''
  socket.setEncoding('utf8')
  socket.on('connect', () => socket.write(JSON.stringify({ tool, args }) + '\n'))
  socket.on('data', chunk => { reply += chunk })
  socket.on('error', () => resolve(unreachable))
  socket.on('close', () => resolve(reply || unreachable))
  signal.addEventListener('abort', () => socket.destroy())
  return promise.then(text => ({
    content: [{ type: 'text' as const, text: text.trim() }],
    isError: 'error' in JSON.parse(text),
  }))
}

await server.connect(new StdioServerTransport())
