import assert from 'node:assert/strict'
import { mkdtempSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { Client } from '@modelcontextprotocol/sdk/client/index.js'
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js'

test('says the game is not reachable when Minecraft is closed', async () => {
  const client = new Client({ name: 'test', version: '1' })
  await client.connect(new StdioClientTransport({
    command: 'node',
    args: [join(import.meta.dirname, 'server.ts')],
    env: { ...process.env as Record<string, string>, XDG_RUNTIME_DIR: mkdtempSync(join(tmpdir(), 'mc-')) },
  }))
  try {
    const result = await client.callTool({ name: 'status', arguments: {} })
    assert.equal(result.isError, true)
    assert.match(JSON.stringify(result.content), /Minecraft is not reachable/)
  } finally {
    await client.close()
  }
})
