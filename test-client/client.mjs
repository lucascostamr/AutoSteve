// Connects with the official MCP client, as AI apps do, to check that the mod's server speaks the protocol.
// Usage: client.mjs http <url> <token> | client.mjs stdio <command> <args...>
import { Client } from '@modelcontextprotocol/sdk/client/index.js'
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js'
import { StreamableHTTPClientTransport } from '@modelcontextprotocol/sdk/client/streamableHttp.js'

const [mode, first, ...rest] = process.argv.slice(2)
const transport = mode === 'stdio'
  ? new StdioClientTransport({ command: first, args: rest })
  : new StreamableHTTPClientTransport(new URL(first), { requestInit: { headers: { Authorization: `Bearer ${rest[0]}` } } })
const client = new Client({ name: 'test', version: '1' })
await client.connect(transport)
const { tools } = await client.listTools()
const result = await client.callTool({ name: 'status', arguments: {} })
console.log(`tools=${tools.length} instructions=${client.getInstructions()?.includes('press K')} ${result.content[0].text}`)
await client.close()
