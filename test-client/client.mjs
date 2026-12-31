// Connects with the official MCP client, as Claude Code would, to check that the mod's server speaks the protocol.
import { Client } from '@modelcontextprotocol/sdk/client/index.js'
import { StreamableHTTPClientTransport } from '@modelcontextprotocol/sdk/client/streamableHttp.js'

const [url, token] = process.argv.slice(2)
const client = new Client({ name: 'test', version: '1' })
await client.connect(new StreamableHTTPClientTransport(new URL(url),
  { requestInit: { headers: { Authorization: `Bearer ${token}` } } }))
const { tools } = await client.listTools()
const result = await client.callTool({ name: 'status', arguments: {} })
console.log(`tools=${tools.length} ${result.content[0].text}`)
await client.close()
